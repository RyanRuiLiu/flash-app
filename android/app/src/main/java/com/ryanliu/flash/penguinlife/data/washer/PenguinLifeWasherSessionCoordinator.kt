package com.ryanliu.flash.penguinlife.data.washer

import android.app.Activity
import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.penguinLifeBusinessMessageOrNull
import com.ryanliu.flash.penguinlife.di.PenguinLifeCoroutineScope
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentGateway
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

private class PaymentAbort : RuntimeException()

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
        private val interceptionStore: PenguinLifeWasherInterceptionStore,
    ) {
        private val mutableState =
            MutableStateFlow<PenguinLifeWasherSessionState>(
                PenguinLifeWasherSessionState.Idle,
            )
        private val paymentMutex = Mutex()
        private var loadJob: Job? = null
        private var paymentJob: Job? = null

        /** 当前状态；UI 只 collect。 */
        val state: StateFlow<PenguinLifeWasherSessionState> = mutableState.asStateFlow()

        /** 进入选程序页：加载设备、SKU 与附加商品。 */
        fun start(
            goodsId: String,
            imei: String,
            deviceName: String,
        ) {
            loadJob?.cancel()
            mutableState.value =
                PenguinLifeWasherSessionState.LoadingDevice(
                    goodsId = goodsId,
                    deviceName = deviceName,
                )
            loadJob =
                scope.launch {
                    try {
                        val (device, skus, attachItems) = loadDeviceParts(goodsId)
                        // 预选上次选中的洗衣类型（全局）；无记录时取第一个可扫码机型。
                        val lastSkuName = lastSkuStore.lastSkuName.first()
                        val defaultSku =
                            skus.firstOrNull { sku ->
                                sku.name == lastSkuName && sku.scanAvailable
                            } ?: skus.firstOrNull { sku -> sku.scanAvailable }
                                ?: skus.firstOrNull()
                        val session =
                            PenguinLifeWasherSession(
                                goodsId = goodsId,
                                deviceName = device.name ?: deviceName,
                                imei = device.imei ?: imei,
                                device = device,
                                skus = skus,
                                attachItems = attachItems,
                                selectedSkuId = defaultSku?.skuId,
                            )
                        // 取消后的旧任务不得覆盖新任务的加载态（goodsId 已被新任务改写）。
                        val current = mutableState.value
                        if (current is PenguinLifeWasherSessionState.LoadingDevice &&
                            current.goodsId == goodsId
                        ) {
                            mutableState.value =
                                PenguinLifeWasherSessionState.SelectingSku(session)
                        }
                    } catch (_: PaymentAbort) {
                        // 失败状态已由 abort()/orAbort() 写入。
                    }
                }
        }

        /** details/skus/attachList 相互无依赖，并发加载；任一失败即整次失败。 */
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

        /** 设备加载三件套：details 快照、SKU 列表、附加商品列表。 */
        private data class DeviceParts(
            val device: PenguinLifeWasherDevice,
            val skus: List<PenguinLifeWasherSku>,
            val attachItems: List<PenguinLifeWasherAttachItem>,
        )

        /** 选择洗衣类型；按钮金额由本地 SKU 价格直接计算。 */
        fun selectSku(skuId: String) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            val sku =
                current.session.skus.firstOrNull { item -> item.skuId == skuId }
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
                    payToken = null,
                )
            mutableState.value = PenguinLifeWasherSessionState.SelectingSku(session)
            sku.name?.let { name -> scope.launch { lastSkuStore.store(name) } }
        }

        /** 勾选/取消附加商品；默认全部不勾选，每品类固定 1 份规格。 */
        fun toggleAttach(attachSkuId: String) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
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
                        payToken = null,
                    )
                mutableState.value = PenguinLifeWasherSessionState.SelectingSku(session)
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
            val session = payableSession() ?: return
            when {
                session.selectedSku == null -> {
                    fail(session, PenguinLifeWasherSessionCopy.SELECT_SKU)
                }

                session.createdOrder != null -> {
                    retryPay(activity)
                }

                else -> {
                    launchPayment { pay(session, activity) }
                }
            }
        }

        /** 支付取消/失败/状态超时后继续支付；复用已有订单并走 againPay。确认下单按钮同样入口。 */
        private fun retryPay(activity: Activity? = null) {
            if (paymentJob?.isActive == true) {
                return
            }
            val session = retryableSession() ?: return
            launchPayment { retry(session, activity) }
        }

        private fun payableSession(): PenguinLifeWasherSession? =
            (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)?.session

        private fun retryableSession(): PenguinLifeWasherSession? =
            (mutableState.value as? PenguinLifeWasherSessionState.SelectingSku)
                ?.session
                ?.takeIf { current -> current.createdOrder != null }

        private fun launchPayment(block: suspend () -> Unit) {
            paymentJob =
                scope.launch {
                    paymentMutex.withLock {
                        try {
                            block()
                        } catch (_: PaymentAbort) {
                            // 失败状态已由 abort()/orAbort() 写入。
                        }
                    }
                }
        }

        private suspend fun pay(
            session: PenguinLifeWasherSession,
            activity: Activity?,
        ) {
            val priced = preparePayment(session)
            val withOrder = createOrder(priced)
            prepayAndPay(withOrder, activity)
        }

        /**
         * 截取模式：经星火选择目标机会话并领取 token。
         * 关闭、已有待支付订单或未选服务时原样返回；每次新的下单尝试重新领取，
         * 以当轮账号的券与积分重新测算。失败按流程中止（Toast 星火侧文案）。
         */
        private suspend fun prepareInterceptionToken(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession =
            when {
                !payTokenProvider.isInterceptionEnabled() -> {
                    session
                }

                session.createdOrder != null -> {
                    session
                }

                session.selectedSku == null -> {
                    session
                }

                else -> {
                    payTokenProvider
                        .acquirePayToken(
                            goodsId = session.goodsId,
                            imei = session.imei.takeIf { it.isNotBlank() },
                            orgId = session.device.orgId,
                            deviceName = session.deviceName,
                        ).fold(
                            onSuccess = { token -> session.copy(payToken = token) },
                            onFailure = { error ->
                                abort(
                                    session,
                                    error.message?.takeIf { it.isNotBlank() }
                                        ?: PenguinLifeWasherSessionCopy.PREVIEW_FAILED,
                                )
                            },
                        )
                }
            }

        private suspend fun preparePayment(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession {
            // 先行置忙（星火取 token 需数秒）：按钮立即转为禁用反馈。
            mutableState.value = PenguinLifeWasherSessionState.PreparingToken(session)
            val intercepted = prepareInterceptionToken(session)
            mutableState.value = PenguinLifeWasherSessionState.Previewing(intercepted)
            val autoPreview =
                orderRepository
                    .preview(
                        itemsJson = buildWasherItemsJson(intercepted),
                        forbiddenPromotionsJson =
                            buildWasherForbiddenPromotions(intercepted.device.orgId),
                        payToken = intercepted.payToken,
                    ).orAbort(intercepted, PenguinLifeWasherSessionCopy.PREVIEW_FAILED)
            val withAuto = intercepted.copy(preview = autoPreview)
            // 截取模式二次测算：显式选中优惠项（券 + 积分），实付与最优净价一致。
            val preview =
                if (intercepted.payToken != null) {
                    mutableState.value = PenguinLifeWasherSessionState.Previewing(withAuto)
                    orderRepository
                        .preview(
                            itemsJson = buildWasherItemsJson(intercepted),
                            promotionsJson =
                                buildWasherReselectedPromotionsJson(autoPreview.promotionsJson),
                            isAutoSelectPromotion = PROMOTION_SELECTION_MANUAL,
                            forbiddenPromotionsJson =
                                buildWasherForbiddenPromotions(intercepted.device.orgId),
                            payToken = intercepted.payToken,
                        ).orAbort(withAuto, PenguinLifeWasherSessionCopy.PREVIEW_FAILED)
                } else {
                    autoPreview
                }
            val priced = withAuto.copy(preview = preview)
            val payPrice = priced.payPrice
            if (payPrice.isNullOrBlank()) {
                abort(priced, PenguinLifeWasherSessionCopy.PRICE_MISSING)
            }
            val channels =
                orderRepository
                    .fetchPayChannels(
                        imei = priced.imei,
                        goodsId = priced.goodsId,
                        payPrice = payPrice,
                        orgId = priced.device.orgId.orEmpty(),
                        combineOrderStatus = preview.tradeType == COMBINED_TRADE_TYPE,
                        payToken = intercepted.payToken,
                    ).orAbort(priced, PenguinLifeWasherSessionCopy.PAY_FAILED)
            val payMethod =
                resolveWasherPayMethod(payPrice, channels)
                    ?: abort(priced, PenguinLifeWasherSessionCopy.NO_ALIPAY)
            val payable = priced.copy(payMethod = payMethod)
            mutableState.value =
                PenguinLifeWasherSessionState.SelectingPayChannel(payable, channels)
            return payable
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
                    .orAbort(session, PenguinLifeWasherSessionCopy.LOCATION_REQUIRED)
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
                    ).orAbort(session, PenguinLifeWasherSessionCopy.CREATE_FAILED)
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
            val orderNo =
                session.paymentOrderNo
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.PREPAY_FAILED,
                    )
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
            val orderNo = session.paymentOrderNo ?: return
            mutableState.value = PenguinLifeWasherSessionState.CheckingDevice(session)
            val channels =
                orderRepository
                    .fetchAgainPayChannels(
                        orderNo,
                        shopId = session.device.shopId.orEmpty(),
                        payToken = session.payToken,
                    ).orAbort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                    )
            val payMethod =
                resolveWasherPayMethod(session.payPrice, channels)
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.NO_ALIPAY,
                    )
            val payable = session.copy(payMethod = payMethod)
            checkHealth(payable)
            prepayAndPay(payable, activity)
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
            val orderNo =
                session.paymentOrderNo
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                    )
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
