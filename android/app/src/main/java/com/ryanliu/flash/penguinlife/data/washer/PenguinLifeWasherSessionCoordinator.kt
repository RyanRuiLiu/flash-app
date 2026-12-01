@file:Suppress("TooManyFunctions")

package com.ryanliu.flash.penguinlife.data.washer

import android.app.Activity
import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.core.washerpay.WasherPayTokenSource
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.penguinLifeBusinessMessageOrNull
import com.ryanliu.flash.penguinlife.di.PenguinLifeCoroutineScope
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentGateway
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentResult
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

private class PaymentAbort : RuntimeException()

/** 测价/渠道失败：userMessage 为可直接展示的用户文案；价格任务静默处理，确认路径透出。 */
private class PricingFailure(
    val userMessage: String,
) : RuntimeException(userMessage)

/**
 * 洗衣机选程序 → 支付 → 启动 → 运行详情的唯一状态机。
 *
 * 所有迁移由 Repository 结果驱动；重复点击由 `paymentJob` 与 [Mutex] 防抖。
 */
@Singleton
@Suppress("TooManyFunctions", "LargeClass")
internal class PenguinLifeWasherSessionCoordinator
    @Inject
    constructor(
        @PenguinLifeCoroutineScope private val scope: CoroutineScope,
        private val deviceRepository: PenguinLifeDeviceRepository,
        private val orderRepository: PenguinLifeWasherOrderRepository,
        private val paymentGateway: PenguinLifeWasherPaymentGateway,
        private val lastSkuStore: PenguinLifeWasherLastSkuStore,
        private val payTokenProvider: WasherPayTokenProvider,
        internal val interceptionStore: PenguinLifeWasherInterceptionStore,
    ) {
        private val mutableState =
            MutableStateFlow<PenguinLifeWasherSessionState>(
                PenguinLifeWasherSessionState.Idle,
            )
        private val paymentMutex = Mutex()
        private var loadJob: Job? = null
        private var paymentJob: Job? = null
        private var priceJob: Job? = null

        /** 当前状态；UI 只 collect。 */
        val state: StateFlow<PenguinLifeWasherSessionState> = mutableState.asStateFlow()

        /** 进入选程序页：设备信息、SKU 与附加商品三路并发加载；token 由测价任务补缺失领取。 */
        fun start(
            goodsId: String,
            imei: String,
            deviceName: String,
        ) {
            loadJob?.cancel()
            priceJob?.cancel()
            mutableState.value =
                PenguinLifeWasherSessionState.LoadingDevice(
                    goodsId = goodsId,
                    deviceName = deviceName,
                )
            loadJob =
                scope.launch {
                    try {
                        val parts = loadDeviceParts(goodsId)
                        // 预选上次选中的洗衣类型（全局）；无记录时取第一个可扫码机型。
                        val lastSkuName = lastSkuStore.lastSkuName.first()
                        val defaultSku =
                            parts.skus.firstOrNull { sku ->
                                sku.name == lastSkuName && sku.scanAvailable
                            } ?: parts.skus.firstOrNull { sku -> sku.scanAvailable }
                                ?: parts.skus.firstOrNull()
                        val session =
                            PenguinLifeWasherSession(
                                goodsId = goodsId,
                                deviceName = parts.device.name ?: deviceName,
                                imei = parts.device.imei ?: imei,
                                device = parts.device,
                                skus = parts.skus,
                                attachItems = parts.attachItems,
                                selectedSkuId = defaultSku?.skuId,
                            )
                        // 取消后的旧任务不得覆盖新任务的加载态（goodsId 已被新任务改写）。
                        val current = mutableState.value
                        if (current is PenguinLifeWasherSessionState.LoadingDevice &&
                            current.goodsId == goodsId
                        ) {
                            mutableState.value =
                                PenguinLifeWasherSessionState.SelectingSku(session)
                            launchPriceJob()
                        }
                    } catch (_: PaymentAbort) {
                        // 失败状态已由 abort()/orAbort() 写入。
                    }
                }
        }

        /** 设备加载三要素并行：details 快照、SKU 列表、附加商品列表（均失败即整次失败）。 */
        private suspend fun loadDeviceParts(goodsId: String): DeviceParts =
            coroutineScope {
                val deviceDeferred =
                    async {
                        deviceRepository
                            .fetchWasherDevice(goodsId)
                            .orAbort(null, PenguinLifeWasherSessionCopy.LOAD_FAILED)
                    }
                val skusDeferred =
                    async {
                        deviceRepository
                            .fetchWasherSkus(goodsId)
                            .orAbort(null, PenguinLifeWasherSessionCopy.LOAD_FAILED)
                    }
                val attachDeferred =
                    async {
                        deviceRepository
                            .fetchWasherAttachItems(goodsId)
                            .orAbort(null, PenguinLifeWasherSessionCopy.LOAD_FAILED)
                    }
                DeviceParts(
                    device = deviceDeferred.await(),
                    skus = skusDeferred.await(),
                    attachItems = attachDeferred.await(),
                )
            }

        /** 设备加载三要素：details 快照、SKU 列表、附加商品列表。 */
        private data class DeviceParts(
            val device: PenguinLifeWasherDevice,
            val skus: List<PenguinLifeWasherSku>,
            val attachItems: List<PenguinLifeWasherAttachItem>,
        )

        /** 选择洗衣类型；保留池会话 token（同账号重测），测价与渠道随选择重建。 */
        fun selectSku(skuId: String) {
            // 支付链从确认点击起贯穿 SelectingSku 相位：期间改选择会被建单覆盖。
            val current =
                (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)
                    ?.takeIf { paymentJob?.isActive != true }
                    ?: return
            val sku =
                current.session.skus
                    .firstOrNull { item -> item.skuId == skuId }
                    // 重复点击已选中的洗衣类型不重置价格与账号搜索。
                    ?.takeIf { skuId != current.session.selectedSkuId }
                    ?: return
            // 选择变化即放弃未支付旧单（服务端自动过期，不会扣款）：确保按新选择重新建单。
            current.session.createdOrder?.let { abandoned ->
                Timber.w("洗衣机选择变更放弃已建订单: %s", abandoned.tradeNo)
            }
            val session =
                current.session.copy(
                    selectedSkuId = skuId,
                    selectedAttachSkuIds =
                        if (sku.attach == 0) {
                            emptySet()
                        } else {
                            current.session.selectedAttachSkuIds
                        },
                    preview = null,
                    createdOrder = null,
                    washerOrder = null,
                    payMethod = null,
                )
            mutableState.value = PenguinLifeWasherSessionState.SelectingSku(session)
            sku.name?.let { name -> scope.launch { lastSkuStore.store(name) } }
            launchPriceJob()
        }

        /** 勾选/取消附加商品；默认全部不勾选，每品类固定 1 份规格。 */
        fun toggleAttach(attachSkuId: String) {
            // 同 selectSku：支付链进行中改选择会被建单覆盖。
            val current =
                (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)
                    ?.takeIf { paymentJob?.isActive != true }
                    ?: return
            val item =
                current.session.attachItems
                    .firstOrNull { attach -> attach.skuId == attachSkuId }
                    ?.takeIf { current.session.selectedSku?.attach != 0 }
                    ?: return
            val wasSelected = attachSkuId in current.session.selectedAttachSkuIds
            val categorySkuIds =
                current.session.attachItems
                    .filter { attach -> attach.categoryCode == item.categoryCode }
                    .map { attach -> attach.skuId }
                    .toSet()
            val selected =
                if (wasSelected) {
                    current.session.selectedAttachSkuIds - attachSkuId
                } else {
                    (current.session.selectedAttachSkuIds - categorySkuIds) + attachSkuId
                }
            if (selected != current.session.selectedAttachSkuIds) {
                // 选择变化即放弃未支付旧单（服务端自动过期）：确保按新选择重新建单。
                val session =
                    current.session.copy(
                        selectedAttachSkuIds = selected,
                        preview = null,
                        createdOrder = null,
                        washerOrder = null,
                        payMethod = null,
                    )
                mutableState.value = PenguinLifeWasherSessionState.SelectingSku(session)
                launchPriceJob()
            }
        }

        /** 确认下单；已有订单时转为继续支付，绝不重复建单。 */
        fun confirmAndPay(activity: Activity? = null) {
            Timber.w(
                "洗衣机确认下单入口: phase=%s paymentJobActive=%s",
                mutableState.value::class.simpleName,
                paymentJob?.isActive == true,
            )
            if (paymentJob?.isActive == true) {
                return
            }
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            val session = current.session
            when {
                session.selectedSku == null -> {
                    fail(session, PenguinLifeWasherSessionCopy.SELECT_SKU)
                }

                current.priceFailed && session.preview == null -> {
                    retryPrice()
                }

                session.createdOrder != null -> {
                    markSubmitting(session, PenguinLifeWasherSessionCopy.CONTINUING_PAY)
                    retryPay(activity)
                }

                else -> {
                    markSubmitting(
                        session,
                        if (session.preview != null) {
                            PenguinLifeWasherSessionCopy.PREPARING_PAY
                        } else {
                            PenguinLifeWasherSessionCopy.FETCHING_PRICE
                        },
                    )
                    launchPayment { pay(session, activity) }
                }
            }
        }

        /** 比价失败后仅重新测价，不建单；成功回确认态，失败保持重试态并提示。 */
        fun retryPrice() {
            if (paymentJob?.isActive == true || priceJob?.isActive == true) {
                return
            }
            val current =
                (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)
                    ?.takeIf { state ->
                        state.priceFailed &&
                            state.session.selectedSku != null &&
                            state.session.preview == null
                    }
                    ?: return
            val session = current.session
            markSubmitting(session, PenguinLifeWasherSessionCopy.FETCHING_PRICE)
            priceJob =
                scope.launch {
                    try {
                        val priced = ensurePriced(session)
                        publishRetryPrice(session, priced)
                    } catch (error: PricingFailure) {
                        Timber.w(error, "重新获取价格失败")
                        failPriceRetry(session, error.userMessage)
                    }
                }
        }

        /** 重测成功：清除提交态与失败标记，回就绪态。 */
        private fun publishRetryPrice(
            captured: PenguinLifeWasherSession,
            priced: PenguinLifeWasherSession,
        ) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            if (current.session !== captured) {
                return
            }
            mutableState.value =
                current.copy(
                    session = priced,
                    priceLoading = false,
                    compareRunning = false,
                    compareIndex = 0,
                    compareTotal = 0,
                    priceFailed = false,
                    submittingLabel = null,
                )
        }

        /** 重测失败：保持重试态并透出用户文案（Toast 反馈）。 */
        private fun failPriceRetry(
            captured: PenguinLifeWasherSession,
            message: String,
        ) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            if (current.session !== captured) {
                return
            }
            mutableState.value =
                current.copy(
                    errorMessage = message,
                    priceLoading = false,
                    compareRunning = false,
                    compareIndex = 0,
                    compareTotal = 0,
                    priceFailed = true,
                    submittingLabel = null,
                )
        }

        /** 点击瞬间写入提交态；进入前台忙态后由忙态文案接管，失败回选程序页时自动清除。 */
        private fun markSubmitting(
            session: PenguinLifeWasherSession,
            label: String,
        ) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            if (current.session !== session) {
                return
            }
            mutableState.value = current.copy(submittingLabel = label)
        }

        /** 支付取消/失败/状态超时后继续支付；复用已有订单并走 againPay。确认下单按钮同样入口。 */
        private fun retryPay(activity: Activity? = null) {
            if (paymentJob?.isActive == true) {
                return
            }
            val session = retryableSession() ?: return
            launchPayment { retry(session, activity) }
        }

        private fun retryableSession(): PenguinLifeWasherSession? =
            (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)
                ?.session
                ?.takeIf { current -> current.createdOrder != null }

        private fun launchPayment(block: suspend () -> Unit) {
            val job =
                scope.launch {
                    paymentMutex.withLock {
                        try {
                            block()
                        } catch (_: PaymentAbort) {
                            // 失败状态已由 abort()/orAbort() 写入。
                        }
                    }
                }
            job.invokeOnCompletion {
                // 支付链结束（成功进运行态或失败回选程序态）后按当前状态决定是否重启后台测价。
                launchPriceJob()
            }
            paymentJob = job
        }

        private suspend fun pay(
            session: PenguinLifeWasherSession,
            activity: Activity?,
        ) {
            // 冻结后台比价/测价：取消剩余候选，读取已确认的当前最优（有价则零测算请求）。
            priceJob?.cancelAndJoin()
            val latest =
                (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)?.session
                    ?: session
            publishPrice(latest, priced = null, loading = true)
            val priced =
                try {
                    ensurePriced(latest)
                } catch (error: PricingFailure) {
                    abort(latest, error.userMessage)
                }
            val withOrder = createOrder(priced)
            prepayAndPay(withOrder, activity)
        }

        /**
         * 后台测价：补缺失式填充 token/preview/渠道，仅更新按钮展示。
         * 截取模式且尚无保留账号时串行比价多个候选；失败静默（按钮回本地估算），
         * 确认下单会在支付任务内重试并透出原因。
         */
        private fun launchPriceJob() {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            val session = current.session
            val canPrice =
                session.createdOrder == null &&
                    session.selectedSku != null &&
                    session.payMethod == null &&
                    paymentJob?.isActive != true
            if (!canPrice) {
                return
            }
            priceJob?.cancel()
            // 启动即置转圈：测价期间按钮可见加载态。
            publishPrice(session, priced = null, loading = true)
            // 失败后的重试沿用单候选补价；仅无报错的首次进入/选择变更执行后台比价。
            val search =
                current.errorMessage == null &&
                    payTokenProvider.isInterceptionEnabled() &&
                    session.payToken == null
            priceJob =
                scope.launch {
                    if (search) {
                        searchBestPrice(session)
                        return@launch
                    }
                    try {
                        val priced = ensurePriced(session)
                        publishPrice(session, priced = priced, loading = false)
                    } catch (error: PricingFailure) {
                        Timber.w(error, "后台测价失败")
                        publishPrice(session, priced = null, loading = false)
                    }
                }
        }

        /**
         * 串行比价：会话源解析一次，逐个领取账号；auto 预估、仅新最优跑 manual 确认。
         *
         * 并发领取会命中重复账号，必须串行；固定执行 [COMPARE_ACCOUNT_COUNT] 个候选，
         * 单个候选失败只跳过。manual 净价是展示与下单的唯一价格来源。
         */
        private suspend fun searchBestPrice(base: PenguinLifeWasherSession) {
            val source =
                payTokenProvider
                    .prepareTokenSource(
                        goodsId = base.goodsId,
                        imei = base.imei.takeIf { it.isNotBlank() },
                        orgId = base.device.orgId,
                        deviceName = base.deviceName,
                    ).getOrElse { error ->
                        Timber.w(error, "比价会话源准备失败")
                        publishComparison(
                            base,
                            COMPARE_ACCOUNT_COUNT,
                            null,
                            running = false,
                            failed = true,
                        )
                        return
                    }
            var best: PenguinLifeWasherSession? = null
            var bestPrice: BigDecimal? = null
            for (index in 1..COMPARE_ACCOUNT_COUNT) {
                coroutineContext.ensureActive()
                val candidate = tryAutoCandidate(source, base)
                if (candidate == null) {
                    publishComparison(
                        base,
                        index,
                        best,
                        running = index < COMPARE_ACCOUNT_COUNT,
                        failed = index == COMPARE_ACCOUNT_COUNT && best == null,
                    )
                    continue
                }
                if (bestPrice == null || candidate.provisionalPrice < bestPrice) {
                    val confirmed = tryConfirmedCandidate(candidate)
                    if (confirmed != null && (bestPrice == null || confirmed.price < bestPrice)) {
                        best = confirmed.session
                        bestPrice = confirmed.price
                    }
                }
                publishComparison(
                    base,
                    index,
                    best,
                    running = index < COMPARE_ACCOUNT_COUNT,
                    failed = index == COMPARE_ACCOUNT_COUNT && best == null,
                )
            }
            finishComparison(base, best)
        }

        /** 比价收尾：无最优标记失败；有最优先恢复就绪态，再后台补支付渠道。 */
        private suspend fun finishComparison(
            base: PenguinLifeWasherSession,
            best: PenguinLifeWasherSession?,
        ) {
            if (best == null) {
                publishComparison(
                    base,
                    COMPARE_ACCOUNT_COUNT,
                    null,
                    running = false,
                    failed = true,
                )
                return
            }
            // 比价已结束：先恢复就绪态，再后台补支付渠道（失败留给确认路径重试）。
            publishComparison(base, COMPARE_ACCOUNT_COUNT, best, running = false)
            val withPayMethod =
                try {
                    ensurePayMethod(best)
                } catch (error: PricingFailure) {
                    Timber.w(error, "比价完成后获取支付渠道失败")
                    best
                }
            publishComparison(base, COMPARE_ACCOUNT_COUNT, withPayMethod, running = false)
        }

        /** 单个候选：领取 token、网关 auto 测价并算预估净价；失败只跳过该候选。 */
        private suspend fun tryAutoCandidate(
            source: WasherPayTokenSource,
            base: PenguinLifeWasherSession,
        ): AutoCandidate? {
            val token = acquireCandidateToken(source)
            val auto = token?.let { value -> tryAutoPreview(base, value) }
            return auto?.let { value ->
                washerProvisionalNetPrice(value.preview)?.let { provisional ->
                    AutoCandidate(
                        session = value.session,
                        preview = value.preview,
                        provisionalPrice = provisional,
                    )
                }
            }
        }

        /** 从会话源领取一个候选 token；失败仅记录并返回 null。 */
        private suspend fun acquireCandidateToken(source: WasherPayTokenSource): String? {
            val result = source.acquireToken()
            val token = result.getOrNull()
            if (token == null) {
                Timber.w(result.exceptionOrNull(), "比价候选领取会话失败")
            }
            return token
        }

        /** 候选 auto 测价（含 401 重领）；失败仅记录并返回 null。 */
        private suspend fun tryAutoPreview(
            base: PenguinLifeWasherSession,
            token: String,
        ): AutoPreview? {
            val result =
                try {
                    autoPreviewWithReissue(
                        base.copy(
                            payToken = token,
                            preview = null,
                            payMethod = null,
                        ),
                    )
                } catch (error: PricingFailure) {
                    Timber.w(error, "比价候选测价失败")
                    null
                } ?: return null
            return AutoPreview(session = result.first, preview = result.second)
        }

        /** 新最优候选跑 manual 确认，返回与下单一致的净价；失败返回 null。 */
        private suspend fun tryConfirmedCandidate(candidate: AutoCandidate): ConfirmedCandidate? {
            val preview =
                try {
                    reselectIfInterception(candidate.session, candidate.preview)
                } catch (error: PricingFailure) {
                    Timber.w(error, "比价候选确认失败")
                    null
                } ?: return null
            val price = preview.realPrice?.toBigDecimalOrNull()
            if (price == null) {
                Timber.w("比价确认价格缺失: %s", preview.realPrice)
            }
            return price?.let { ConfirmedCandidate(candidate.session.copy(preview = preview), it) }
        }

        /** 比价进度与当前最优：选择未变且未进入支付时才写回。 */
        private fun publishComparison(
            base: PenguinLifeWasherSession,
            index: Int,
            best: PenguinLifeWasherSession?,
            running: Boolean = true,
            failed: Boolean = false,
        ) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            if (!current.session.sameSelectionAs(base) || paymentJob?.isActive == true) {
                return
            }
            mutableState.value =
                current.copy(
                    session = best ?: current.session,
                    priceLoading = false,
                    compareRunning = running,
                    compareIndex = index,
                    compareTotal = COMPARE_ACCOUNT_COUNT,
                    priceFailed = failed && best == null,
                )
        }

        /** 页面销毁时取消后台比价/测价；已发起的支付任务保持不变。 */
        fun cancelPriceJob() {
            priceJob?.cancel()
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            if (!current.compareRunning) {
                return
            }
            mutableState.value =
                current.copy(
                    compareRunning = false,
                    compareIndex = 0,
                    compareTotal = 0,
                    priceLoading = false,
                    priceFailed = false,
                )
        }

        /** 仅当状态仍指向测价启动时的同一 session（选择未变）才写回，过期结果丢弃。 */
        private fun publishPrice(
            captured: PenguinLifeWasherSession,
            priced: PenguinLifeWasherSession?,
            loading: Boolean,
        ) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            if (current.session !== captured) {
                return
            }
            mutableState.value =
                current.copy(
                    session = priced ?: current.session,
                    priceLoading = loading,
                    compareRunning = false,
                    compareIndex = 0,
                    compareTotal = 0,
                    priceFailed = false,
                )
        }

        /**
         * 补缺失式测价：token 缺才领（星火）、preview 缺才测（网关）、渠道/支付方式缺才解析。
         * 价格任务与确认下单共用；失败抛 [PricingFailure]，消息为可直接展示的用户文案。
         */
        private suspend fun ensurePriced(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession = ensurePayMethod(ensurePreview(ensureToken(session)))

        /**
         * 会话模式与开关一致（token 有无 == 开关态）时按补缺失返回；不一致整组作废——
         * 页面停留期间切换开关后，token=账号=价格必须贯穿（确认一次点击自愈，换模式重取）。
         * 未支付旧单随作废（服务端自动过期）：否则按新模式重取 token 后仍对旧池单续付，跨账号必然被拒。
         */
        private suspend fun ensureToken(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession {
            val enabled = payTokenProvider.isInterceptionEnabled()
            val base =
                if ((session.payToken != null) == enabled) {
                    session
                } else {
                    session.copy(
                        payToken = null,
                        preview = null,
                        payMethod = null,
                        createdOrder = null,
                        washerOrder = null,
                    )
                }
            if (base.payToken != null || !enabled) {
                return base
            }
            val source =
                payTokenProvider
                    .prepareTokenSource(
                        goodsId = base.goodsId,
                        imei = base.imei.takeIf { it.isNotBlank() },
                        orgId = base.device.orgId,
                        deviceName = base.deviceName,
                    ).getOrElse { error ->
                        throw PricingFailure(
                            error.message ?: PenguinLifeWasherSessionCopy.PREVIEW_FAILED,
                        )
                    }
            val token =
                source.acquireToken().getOrElse { error ->
                    throw PricingFailure(
                        error.message ?: PenguinLifeWasherSessionCopy.PREVIEW_FAILED,
                    )
                }
            return base.copy(payToken = token)
        }

        /**
         * preview 缺失时测算：自动选优 +（截取模式）显式重选，实付与最优净价一致。
         * 截取会话登录态被拒（token 过期）时作废 token 重领一次后重测，避免停留页面
         * 期间会话过期后陷入「价格获取失败」循环。
         */
        private suspend fun ensurePreview(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession {
            if (session.preview != null) {
                return session
            }
            val (effective, autoPreview) = autoPreviewWithReissue(session)
            val preview = reselectIfInterception(effective, autoPreview)
            return effective.copy(preview = preview)
        }

        /** 首测；截取会话登录态被拒时作废 token 重领一次后重测，失败统一转 PricingFailure。 */
        private suspend fun autoPreviewWithReissue(
            session: PenguinLifeWasherSession,
        ): Pair<PenguinLifeWasherSession, PenguinLifeWasherPreview> =
            runCatching {
                session to previewOnce(session, payToken = session.payToken)
            }.getOrElse { error ->
                if (error is CancellationException) {
                    throw error
                }
                if (session.payToken == null ||
                    error !is PenguinLifeError.NotLoggedIn
                ) {
                    throw PricingFailure(
                        pricingStepMessage(error, PenguinLifeWasherSessionCopy.PREVIEW_FAILED),
                    )
                }
                reissueAndPreview(session)
            }

        /** 重领截取会话并重测；失败统一转 PricingFailure（原始错误穿透上层捕获会卡死状态机）。 */
        private suspend fun reissueAndPreview(
            session: PenguinLifeWasherSession,
        ): Pair<PenguinLifeWasherSession, PenguinLifeWasherPreview> {
            val reissued = ensureToken(session.copy(payToken = null))
            val retryPreview =
                runCatching { previewOnce(reissued, payToken = reissued.payToken) }
                    .getOrElse { second ->
                        if (second is CancellationException) {
                            throw second
                        }
                        throw PricingFailure(
                            pricingStepMessage(second, PenguinLifeWasherSessionCopy.PREVIEW_FAILED),
                        )
                    }
            return reissued to retryPreview
        }

        /** 截取模式二次测算：显式选中优惠项（券 + 积分）；原生模式自动选优即净价。 */
        private suspend fun reselectIfInterception(
            session: PenguinLifeWasherSession,
            autoPreview: PenguinLifeWasherPreview,
        ): PenguinLifeWasherPreview =
            if (session.payToken == null) {
                autoPreview
            } else {
                orderRepository
                    .preview(
                        itemsJson = buildWasherItemsJson(session),
                        promotionsJson =
                            buildWasherReselectedPromotionsJson(autoPreview.promotionsJson),
                        isAutoSelectPromotion = PROMOTION_SELECTION_MANUAL,
                        forbiddenPromotionsJson =
                            buildWasherForbiddenPromotions(session.device.orgId),
                        payToken = session.payToken,
                    ).getOrElse { error ->
                        throw PricingFailure(
                            pricingStepMessage(error, PenguinLifeWasherSessionCopy.PREVIEW_FAILED),
                        )
                    }
            }

        /** 单次 preview 请求（自动选优）；原始错误向外传播（重领判定按错误类型）。 */
        private suspend fun previewOnce(
            session: PenguinLifeWasherSession,
            payToken: String?,
        ): PenguinLifeWasherPreview =
            orderRepository
                .preview(
                    itemsJson = buildWasherItemsJson(session),
                    forbiddenPromotionsJson =
                        buildWasherForbiddenPromotions(session.device.orgId),
                    payToken = payToken,
                ).getOrThrow()

        /**
         * 渠道与支付方式缺失时解析并缓存；渠道查询遇截取会话登录态被拒（preview 已缓存时
         * 不会触发重领路径）时作废 token 重领一次后重解析。
         */
        private suspend fun ensurePayMethod(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession {
            if (session.payMethod != null) {
                return session
            }
            return try {
                session.copy(payMethod = resolvePayMethod(session))
            } catch (error: PricingFailure) {
                if (session.payToken == null) {
                    throw error
                }
                // 价格与 token 无关（preview 保留），仅作废 token 重领后重查渠道。
                val reissued = ensureToken(session.copy(payToken = null))
                val withPreview = reissued.copy(preview = session.preview)
                withPreview.copy(payMethod = resolvePayMethod(withPreview))
            }
        }

        /** 渠道解析：0 元单优先余额，其余优先支付宝。 */
        private suspend fun resolvePayMethod(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherPayMethod {
            val payPrice =
                session.payPrice
                    ?: throw PricingFailure(PenguinLifeWasherSessionCopy.PRICE_MISSING)
            val channels = fetchUsableChannels(payPrice, session)
            return resolveWasherPayMethod(payPrice, channels)
                ?: throw PricingFailure(PenguinLifeWasherSessionCopy.NO_ALIPAY)
        }

        /** 按测算净价取可用支付渠道（余额/支付宝）。 */
        private suspend fun fetchUsableChannels(
            payPrice: String,
            session: PenguinLifeWasherSession,
        ): List<PenguinLifeWasherPayChannel> =
            orderRepository
                .fetchPayChannels(
                    imei = session.imei,
                    goodsId = session.goodsId,
                    payPrice = payPrice,
                    orgId = session.device.orgId.orEmpty(),
                    combineOrderStatus = session.preview?.tradeType == COMBINED_TRADE_TYPE,
                    payToken = session.payToken,
                ).getOrElse { error ->
                    throw PricingFailure(
                        pricingStepMessage(error, PenguinLifeWasherSessionCopy.PAY_FAILED),
                    )
                }

        private suspend fun createOrder(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession {
            mutableState.value = PenguinLifeWasherSessionState.CheckingDevice(session)
            checkHealth(session)
            mutableState.value = PenguinLifeWasherSessionState.CheckingLocation(session)
            val needsLocation =
                orderRepository
                    .checkLocation(session.imei, session.device.orgId.orEmpty())
                    .orAbort(session, PenguinLifeWasherSessionCopy.LOCATION_CHECK_FAILED)
            if (needsLocation) {
                abort(session, PenguinLifeWasherSessionCopy.LOCATION_REQUIRED)
            }
            val location = resolveLocation(orderRepository, session)
            mutableState.value = PenguinLifeWasherSessionState.CreatingOrder(session)
            // 截取模式：promotions 为显式选中项 + 排除条目（实付与测算净价一致）；
            // 原生模式：仅排除条目，优惠由服务端自动选优。
            val promotionsJson =
                if (session.payToken != null) {
                    buildWasherCreatePromotionsJson(
                        session.preview?.promotionsJson,
                        session.device.orgId,
                    )
                } else {
                    buildWasherForbiddenPromotions(session.device.orgId)
                }
            val created =
                orderRepository
                    .createOrder(
                        imei = session.imei,
                        categoryCode = session.device.categoryCode,
                        lat = location.first,
                        lng = location.second,
                        itemsJson = buildWasherItemsJson(session),
                        promotionsJson = promotionsJson,
                        payToken = session.payToken,
                    ).orAbort(
                        // 建单失败：当轮账号作废（token/测算/渠道全清），重测换新账号。
                        session.copy(payToken = null, preview = null, payMethod = null),
                        PenguinLifeWasherSessionCopy.CREATE_FAILED,
                    )
            val washerOrder =
                if (created.combineNo != null) {
                    val withCreated = session.copy(createdOrder = created)
                    orderRepository
                        .fetchCombineDetail(created.combineNo, payToken = session.payToken)
                        .orAbort(
                            withCreated,
                            PenguinLifeWasherSessionCopy.COMBINE_DETAIL_FAILED,
                        ).washerOrder
                        ?: abort(
                            withCreated,
                            PenguinLifeWasherSessionCopy.COMBINE_DETAIL_FAILED,
                        )
                } else {
                    null
                }
            val withOrder = session.copy(createdOrder = created, washerOrder = washerOrder)
            // 建单成功即登记截取单：支付/启动任一环节中断（离场、杀进程），主页卡仍可
            // 凭池会话查询该单状态；未支付单由服务端自动过期，卡片刷新按终态剔除。
            registerInterceptionOrder(withOrder)
            return withOrder
        }

        private suspend fun prepayAndPay(
            session: PenguinLifeWasherSession,
            activity: Activity?,
        ) {
            val orderNo = session.paymentOrderNo
            val payMethod =
                session.payMethod
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                    )
            if (payMethod == PenguinLifeWasherPayMethod.Balance) {
                mutableState.value =
                    PenguinLifeWasherSessionState.PayingBalance(session)
                orderRepository
                    .payWithBalance(orderNo, payToken = session.payToken)
                    .orAbort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                    )
                startAndLoad(session)
                return
            }
            val payment =
                orderRepository
                    .prepay(
                        orderNo,
                        payType = payMethod.payType,
                        payToken = session.payToken,
                    ).orAbort(
                        session,
                        PenguinLifeWasherSessionCopy.PREPAY_FAILED,
                    )
            if (payment.prepayParam.isBlank()) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.PREPAY_FAILED,
                )
            }
            mutableState.value = PenguinLifeWasherSessionState.Paying(session, payment)
            handlePaymentResult(session, payment, activity)
        }

        private suspend fun retry(
            session: PenguinLifeWasherSession,
            activity: Activity?,
        ) {
            // 会话模式与开关一致性对齐：切换后旧单作废（服务端自动过期），按新模式全新下单。
            val aligned =
                try {
                    ensureToken(session)
                } catch (error: PricingFailure) {
                    abort(session, error.userMessage)
                }
            if (aligned.createdOrder == null) {
                pay(aligned, activity)
                return
            }
            mutableState.value = PenguinLifeWasherSessionState.CheckingDevice(aligned)
            val (effective, channels) = retryChannels(aligned) ?: return
            val payMethod =
                resolveWasherPayMethod(effective.payPrice, channels)
                    ?: abort(
                        effective,
                        PenguinLifeWasherSessionCopy.NO_ALIPAY,
                    )
            val payable = effective.copy(payMethod = payMethod)
            checkHealth(payable)
            prepayAndPay(payable, activity)
        }

        /**
         * 续付渠道查询；截取会话登录态被拒（token 过期）时作废 token 重领一次后重查。
         * 重领后按新 token 复查已支付（旧 token 下状态不可信）：已支付直接启动并返回 null。
         */
        private suspend fun retryChannels(
            aligned: PenguinLifeWasherSession,
        ): Pair<PenguinLifeWasherSession, List<PenguinLifeWasherPayChannel>>? {
            val orderNo = aligned.paymentOrderNo
            var effectiveToken = aligned.payToken
            val channels =
                orderRepository
                    .fetchAgainPayChannels(
                        orderNo,
                        shopId = aligned.device.shopId.orEmpty(),
                        payToken = aligned.payToken,
                    ).getOrElse { error ->
                        if (aligned.payToken == null ||
                            error !is PenguinLifeError.NotLoggedIn
                        ) {
                            abort(
                                aligned,
                                error.penguinLifeBusinessMessageOrNull()?.takeIf { it.isNotBlank() }
                                    ?: PenguinLifeWasherSessionCopy.PAY_FAILED,
                            )
                        }
                        val reissued =
                            try {
                                ensureToken(aligned.copy(payToken = null))
                            } catch (error: PricingFailure) {
                                // 重领失败转 abort 语义：PricingFailure 逃逸 launchPayment 会卡死状态机。
                                abort(aligned, error.userMessage)
                            }
                        effectiveToken = reissued.payToken
                        orderRepository
                            .fetchAgainPayChannels(
                                orderNo,
                                shopId = aligned.device.shopId.orEmpty(),
                                payToken = effectiveToken,
                            ).orAbort(
                                aligned,
                                PenguinLifeWasherSessionCopy.PAY_FAILED,
                            )
                    }
            // 订单已支付（确认超时/启动失败后的续付；token 重领后旧状态查询不可信）：直接启动防重复扣款。
            if (resumeIfRepaid(orderNo, aligned, effectiveToken)) {
                return null
            }
            return aligned.copy(payToken = effectiveToken) to channels
        }

        /** 续付前按当前 token 复查支付状态；已支付直接启动设备并返回 true。 */
        private suspend fun resumeIfRepaid(
            orderNo: String,
            session: PenguinLifeWasherSession,
            effectiveToken: String?,
        ): Boolean {
            val repaid =
                session.payMethod?.let { method ->
                    orderRepository
                        .payStatus(orderNo, payType = method.payType, payToken = effectiveToken)
                        .getOrNull() == true
                } == true
            if (repaid) {
                startAndLoad(session.copy(payToken = effectiveToken))
            }
            return repaid
        }

        private suspend fun handlePaymentResult(
            session: PenguinLifeWasherSession,
            payment: PenguinLifeWasherPrePay,
            activity: Activity?,
        ) {
            when (val result = paymentGateway.pay(activity, payment.prepayParam)) {
                PenguinLifeWasherPaymentResult.Success -> {
                    completePayment(session)
                }

                PenguinLifeWasherPaymentResult.Cancelled -> {
                    abort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_CANCELLED,
                    )
                }

                is PenguinLifeWasherPaymentResult.Failed -> {
                    abort(
                        session,
                        result.message ?: PenguinLifeWasherSessionCopy.PAY_FAILED,
                    )
                }
            }
        }

        private suspend fun completePayment(session: PenguinLifeWasherSession) {
            pollPaymentStatus(session)
            startAndLoad(session)
        }

        private suspend fun pollPaymentStatus(session: PenguinLifeWasherSession) {
            val orderNo = session.paymentOrderNo
            val payType =
                session.payMethod
                    ?.payType
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                    )
            mutableState.value = PenguinLifeWasherSessionState.PollingPayStatus(session)
            if (!pollUntilTrue(PAY_STATUS_ATTEMPTS, POLL_DELAY_MILLIS) {
                    orderRepository
                        .payStatus(orderNo, payType = payType, payToken = session.payToken)
                        .onFailure { error -> Timber.w(error, "支付状态轮询失败") }
                        .getOrNull()
                }
            ) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.PAY_STATUS_TIMEOUT,
                )
            }
        }

        private suspend fun startAndLoad(session: PenguinLifeWasherSession) {
            mutableState.value = PenguinLifeWasherSessionState.Starting(session)
            val startOrderNo =
                session.startOrderNo
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.START_FAILED,
                    )
            if (!pollUntilTrue(START_ATTEMPTS, POLL_DELAY_MILLIS) {
                    orderRepository
                        .deviceIsStart(startOrderNo, payToken = session.payToken)
                        .onFailure { error -> Timber.w(error, "设备启动轮询失败") }
                        .getOrNull()
                }
            ) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.START_FAILED,
                )
            }
            loadDetail(session)
        }

        /** 建单成功即登记截取单（orderId 为洗衣机子单），供主页卡凭池会话查询剩余时间。 */
        private suspend fun registerInterceptionOrder(session: PenguinLifeWasherSession) {
            val payToken =
                session.payToken ?: return
            val orderId =
                session.detailOrderId ?: return
            interceptionStore.register(
                PenguinLifeWasherInterceptionEntry(
                    orderId = orderId,
                    goodsId = session.goodsId,
                    payToken = payToken,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }

        private suspend fun checkHealth(session: PenguinLifeWasherSession) {
            val health =
                orderRepository
                    .checkDevice(session.goodsId)
                    .orAbort(session, PenguinLifeWasherSessionCopy.HEALTH_FAILED)
            if (!health.health) {
                abort(
                    session,
                    health.faultDesc ?: PenguinLifeWasherSessionCopy.HEALTH_FAILED,
                )
            }
            val msgId = health.msgId
            if (msgId.isNullOrBlank()) {
                return
            }
            if (!pollUntilTrue(START_ATTEMPTS, POLL_DELAY_MILLIS) {
                    orderRepository
                        .syncMachine(msgId)
                        .onFailure { error -> Timber.w(error, "设备同步轮询失败") }
                        .getOrNull()
                }
            ) {
                abort(session, PenguinLifeWasherSessionCopy.HEALTH_TIMEOUT)
            }
        }

        private suspend fun loadDetail(session: PenguinLifeWasherSession) {
            val orderId = session.detailOrderId ?: return
            mutableState.value = PenguinLifeWasherSessionState.LoadingOrderDetail(session)
            val detail =
                orderRepository
                    .fetchOrderDetail(orderId, payToken = session.payToken)
                    .getOrElse { error ->
                        val message =
                            error.penguinLifeBusinessMessageOrNull()?.takeIf { it.isNotBlank() }
                                ?: PenguinLifeWasherSessionCopy.DETAIL_FAILED
                        // 运行态详情加载失败不回选程序页（防误重复下单）：保持 Running + Toast。
                        Timber.w(error, "洗衣机订单详情加载失败")
                        mutableState.value =
                            PenguinLifeWasherSessionState.Running(
                                session = session,
                                order = session.washerOrder,
                                message = message,
                            )
                        return
                    }
            val updated = session.copy(washerOrder = detail)
            if (detail.orderStatus == PenguinLifeWasherOrderStatus.COMPLETED) {
                mutableState.value = PenguinLifeWasherSessionState.Completed(updated, detail)
            } else {
                mutableState.value = PenguinLifeWasherSessionState.Running(updated, detail)
            }
        }

        /**
         * 失败处理：失败不冻结页面。有设备内容时回选程序表单（反馈经 Toast，已建订单保留，
         * 再点确认即续付不重复建单）；仅整页无内容（设备加载失败）写 Failed 由页面显示文案。
         */
        private fun fail(
            session: PenguinLifeWasherSession?,
            message: String,
        ) {
            Timber.w("洗衣机流程中止: %s", message)
            mutableState.value =
                if (session == null) {
                    PenguinLifeWasherSessionState.Failed(
                        session = null,
                        message = message,
                    )
                } else {
                    PenguinLifeWasherSessionState.SelectingSku(
                        session = session,
                        errorMessage = message,
                    )
                }
        }

        private fun abort(
            session: PenguinLifeWasherSession?,
            message: String,
        ): Nothing {
            fail(session, message)
            throw PaymentAbort()
        }

        private fun <T> Result<T>.orAbort(
            session: PenguinLifeWasherSession?,
            fallback: String,
        ): T =
            getOrElse { error ->
                Timber.w(error, "洗衣机流程异常中止")
                abort(
                    session = session,
                    // 业务失败透传服务端原因；传输/解析失败用当前步骤的语境文案。
                    message =
                        error
                            .penguinLifeBusinessMessageOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: fallback,
                )
            }

        private companion object {
            const val COMBINED_TRADE_TYPE = 2

            /** 截取模式每次进页串行比价的候选账号数。 */
            const val COMPARE_ACCOUNT_COUNT = 5

            const val PROMOTION_SELECTION_MANUAL = "0"
            const val POLL_DELAY_MILLIS = 1_000L
            const val PAY_STATUS_ATTEMPTS = 10
            const val START_ATTEMPTS = 24
        }
    }

private suspend fun pollUntilTrue(
    attempts: Int,
    delayMillis: Long,
    query: suspend () -> Boolean?,
): Boolean {
    repeat(attempts) {
        if (query() == true) {
            return true
        }
        delay(delayMillis)
    }
    return false
}

/** 业务失败透传服务端原因；传输/解析失败用当前步骤的语境文案。 */
private fun pricingStepMessage(
    error: Throwable,
    fallback: String,
): String =
    error.penguinLifeBusinessMessageOrNull()?.takeIf { it.isNotBlank() }
        ?: fallback

/** 比价结果只对同一选择有效：商品、SKU 与附加商品一致才写回。 */
private fun PenguinLifeWasherSession.sameSelectionAs(other: PenguinLifeWasherSession): Boolean =
    goodsId == other.goodsId &&
        selectedSkuId == other.selectedSkuId &&
        selectedAttachSkuIds == other.selectedAttachSkuIds

/** 候选 auto 测价结果：含 401 重领后的 session 与 auto preview。 */
private data class AutoPreview(
    val session: PenguinLifeWasherSession,
    val preview: PenguinLifeWasherPreview,
)

/** 候选 auto 预估结果：预估净价只用于决定是否跑 manual。 */
private data class AutoCandidate(
    val session: PenguinLifeWasherSession,
    val preview: PenguinLifeWasherPreview,
    val provisionalPrice: BigDecimal,
)

/** manual 确认后的候选；price 为展示与下单使用的净价。 */
private data class ConfirmedCandidate(
    val session: PenguinLifeWasherSession,
    val price: BigDecimal,
)

private suspend fun resolveLocation(
    orderRepository: PenguinLifeWasherOrderRepository,
    session: PenguinLifeWasherSession,
): Pair<String, String> {
    val orgId =
        session.device.orgId?.toLongOrNull()
            ?: return ZERO_LOCATION
    val outline =
        orderRepository
            .fetchShopOutline(orgId, session.goodsId)
            .onFailure { error -> Timber.w(error, "门店轮廓获取失败，回退零坐标") }
            .getOrNull()
    val lat = outline?.lat
    val lng = outline?.lng
    return if (lat == null || lng == null) {
        ZERO_LOCATION
    } else {
        lat.toString() to lng.toString()
    }
}

private val ZERO_LOCATION = "0" to "0"
