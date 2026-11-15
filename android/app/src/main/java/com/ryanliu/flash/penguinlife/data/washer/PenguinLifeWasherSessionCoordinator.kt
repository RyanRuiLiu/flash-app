package com.ryanliu.flash.penguinlife.data.washer

import android.app.Activity
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.di.PenguinLifeCoroutineScope
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentGateway
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentResult
import com.ryanliu.flash.penguinlife.remote.penguinLifeBusinessMessageOrNull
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
    ) {
        private val mutableState =
            MutableStateFlow<PenguinLifeWasherSessionState>(
                PenguinLifeWasherSessionState.Idle,
            )
        private val paymentMutex = Mutex()
        private var loadJob: Job? = null
        private var paymentJob: Job? = null

        /** 轮询间隔；测试置 0。 */
        internal var pollDelayMillis: Long = POLL_DELAY_MILLIS

        /** `order/pay_status` 轮询次数。 */
        internal var payStatusAttempts: Int = PAY_STATUS_ATTEMPTS

        /** `machine/sync` 与 `machine/device_is_start` 轮询次数。 */
        internal var startAttempts: Int = START_ATTEMPTS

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
                        // details/skus/attachList 相互无依赖，并发加载；任一失败即整次失败。
                        val (device, skus, attachItems) =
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
                                Triple(
                                    deviceDeferred.await(),
                                    skusDeferred.await(),
                                    attachDeferred.await(),
                                )
                            }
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
                        mutableState.value =
                            PenguinLifeWasherSessionState.SelectingSku(session)
                    } catch (_: PaymentAbort) {
                        // 失败状态已由 abort()/orAbort() 写入。
                    }
                }
        }

        /** 选择洗衣类型；按钮金额由本地 SKU 价格直接计算。 */
        fun selectSku(skuId: String) {
            val current =
                mutableState.value as? PenguinLifeWasherSessionState.SelectingSku
                    ?: return
            val sku =
                current.session.skus.firstOrNull { item -> item.skuId == skuId }
                    ?: return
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
                val session =
                    current.session.copy(selectedAttachSkuIds = selected, preview = null)
                mutableState.value = PenguinLifeWasherSessionState.SelectingSku(session)
            }
        }

        /** 确认下单；已有订单时转为继续支付，绝不重复建单。 */
        fun confirmAndPay(activity: Activity? = null) {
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

        /** 从服务端待支付列表继续支付；复用订单，不重新建单。 */
        fun continuePendingOrder(
            order: PenguinLifeWasherPendingOrder,
            activity: Activity? = null,
        ) {
            if (paymentJob?.isActive == true) {
                return
            }
            val session =
                when (val current = mutableState.value) {
                    is PenguinLifeWasherSessionState.SelectingSku -> current.session
                    is PenguinLifeWasherSessionState.Failed -> current.session
                    else -> null
                } ?: return
            paymentJob =
                scope.launch {
                    paymentMutex.withLock {
                        try {
                            val created =
                                PenguinLifeWasherCreatedOrder(
                                    tradeType = if (order.combineNo == null) 1 else 2,
                                    tradeNo = order.combineNo ?: order.orderNo,
                                    orderId = order.orderId.takeIf { order.combineNo == null },
                                    combineNo = order.combineNo,
                                    subOrders = emptyList(),
                                )
                            val washerOrder =
                                order.combineNo?.let { combineNo ->
                                    orderRepository
                                        .fetchCombineDetail(combineNo)
                                        .orAbort(
                                            session,
                                            PenguinLifeWasherSessionCopy.COMBINE_DETAIL_FAILED,
                                            canRetryPay = true,
                                        ).washerOrder
                                        ?: abort(
                                            session,
                                            PenguinLifeWasherSessionCopy.COMBINE_DETAIL_FAILED,
                                            canRetryPay = true,
                                        )
                                }
                            retry(
                                session.copy(
                                    createdOrder = created,
                                    washerOrder = washerOrder,
                                ),
                                activity,
                            )
                        } catch (_: PaymentAbort) {
                            // 失败状态已写入。
                        }
                    }
                }
        }

        /** 取消待支付订单；组合单用 combine cancel，主 SKU 用 order/cancel。 */
        suspend fun cancelPendingOrder(order: PenguinLifeWasherPendingOrder): Result<Unit> =
            if (order.combineNo != null) {
                orderRepository.cancelCombine(order.combineNo)
            } else {
                orderRepository.cancelOrder(order.orderId)
            }

        /** 支付取消/失败/状态超时后继续支付；复用已有订单并走 againPay。 */
        fun retryPay(activity: Activity? = null) {
            if (paymentJob?.isActive == true) {
                return
            }
            val session = retryableSession() ?: return
            launchPayment { retry(session, activity) }
        }

        /** 运行页手动刷新。 */
        fun refreshRunning() {
            val session =
                when (val current = mutableState.value) {
                    is PenguinLifeWasherSessionState.Running -> {
                        current.session
                    }

                    is PenguinLifeWasherSessionState.Failed -> {
                        current.takeIf { failed -> failed.canRefreshOrder }?.session
                    }

                    else -> {
                        null
                    }
                } ?: return
            scope.launch {
                paymentMutex.withLock {
                    loadDetail(session)
                }
            }
        }

        /** 取消未支付订单；组合单调用服务端取消，主 SKU 只清本地引用。 */
        fun cancelUnpaid() {
            val session =
                when (val current = mutableState.value) {
                    is PenguinLifeWasherSessionState.SelectingSku -> current.session
                    is PenguinLifeWasherSessionState.Failed -> current.session
                    else -> null
                }?.takeIf { current -> current.createdOrder != null } ?: return
            scope.launch {
                val combineNo = session.createdOrder?.combineNo
                if (combineNo != null) {
                    orderRepository.cancelCombine(combineNo)
                }
                val cleared =
                    session.copy(
                        preview = null,
                        createdOrder = null,
                        washerOrder = null,
                    )
                mutableState.value = PenguinLifeWasherSessionState.SelectingSku(cleared)
            }
        }

        private fun payableSession(): PenguinLifeWasherSession? =
            when (val current = mutableState.value) {
                is PenguinLifeWasherSessionState.SelectingSku -> {
                    current.session
                }

                is PenguinLifeWasherSessionState.Failed -> {
                    current.takeIf { failed -> failed.canRetryPay }?.session
                }

                else -> {
                    null
                }
            }

        private fun retryableSession(): PenguinLifeWasherSession? =
            when (val current = mutableState.value) {
                is PenguinLifeWasherSessionState.SelectingSku -> current.session
                is PenguinLifeWasherSessionState.Failed -> current.session
                else -> null
            }?.takeIf { current -> current.createdOrder != null }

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

        private suspend fun preparePayment(
            session: PenguinLifeWasherSession,
        ): PenguinLifeWasherSession {
            mutableState.value = PenguinLifeWasherSessionState.Previewing(session)
            val preview =
                orderRepository
                    .preview(
                        itemsJson = buildWasherItemsJson(session),
                        isAutoSelectPromotion = AUTO_SELECT_PROMOTION,
                        forbiddenPromotionsJson =
                            buildWasherForbiddenPromotions(session.device.orgId),
                    ).orAbort(session, PenguinLifeWasherSessionCopy.PREVIEW_FAILED)
            val priced = session.copy(preview = preview)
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
                    ).orAbort(priced, PenguinLifeWasherSessionCopy.PAY_FAILED)
            if (channels.none { channel -> channel.isUsableAlipay() }) {
                abort(priced, PenguinLifeWasherSessionCopy.NO_ALIPAY)
            }
            mutableState.value =
                PenguinLifeWasherSessionState.SelectingPayChannel(priced, channels)
            return priced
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
            val created =
                orderRepository
                    .createOrder(
                        imei = session.imei,
                        categoryCode = session.device.categoryCode,
                        lat = location.first,
                        lng = location.second,
                        itemsJson = buildWasherItemsJson(session),
                        promotionsJson = buildWasherForbiddenPromotions(session.device.orgId),
                    ).orAbort(session, PenguinLifeWasherSessionCopy.CREATE_FAILED)
            val washerOrder =
                if (created.combineNo != null) {
                    val withCreated = session.copy(createdOrder = created)
                    orderRepository
                        .fetchCombineDetail(created.combineNo)
                        .orAbort(
                            withCreated,
                            PenguinLifeWasherSessionCopy.COMBINE_DETAIL_FAILED,
                            canRetryPay = true,
                        ).washerOrder
                        ?: abort(
                            withCreated,
                            PenguinLifeWasherSessionCopy.COMBINE_DETAIL_FAILED,
                            canRetryPay = true,
                        )
                } else {
                    null
                }
            return session.copy(createdOrder = created, washerOrder = washerOrder)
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
                        canRetryPay = true,
                    )
            val payment =
                orderRepository
                    .prepay(orderNo)
                    .orAbort(
                        session,
                        PenguinLifeWasherSessionCopy.PREPAY_FAILED,
                        canRetryPay = true,
                    )
            if (payment.prepayParam.isBlank()) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.PREPAY_FAILED,
                    canRetryPay = true,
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
                    .fetchAgainPayChannels(orderNo, session.device.shopId.orEmpty())
                    .orAbort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                        canRetryPay = true,
                    )
            if (channels.none { channel -> channel.isUsableAlipay() }) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.NO_ALIPAY,
                    canRetryPay = true,
                )
            }
            checkHealth(session)
            prepayAndPay(session, activity)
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
                        canRetryPay = true,
                    )
                }

                is PenguinLifeWasherPaymentResult.Failed -> {
                    abort(
                        session,
                        result.message ?: PenguinLifeWasherSessionCopy.PAY_FAILED,
                        canRetryPay = true,
                    )
                }
            }
        }

        private suspend fun completePayment(session: PenguinLifeWasherSession) {
            val orderNo =
                session.paymentOrderNo
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.PAY_FAILED,
                        canRetryPay = true,
                    )
            mutableState.value = PenguinLifeWasherSessionState.PollingPayStatus(session)
            if (!pollUntilTrue(payStatusAttempts, pollDelayMillis) {
                    orderRepository.payStatus(orderNo).getOrNull()
                }
            ) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.PAY_STATUS_TIMEOUT,
                    canRetryPay = true,
                )
            }
            mutableState.value = PenguinLifeWasherSessionState.Starting(session)
            val startOrderNo =
                session.startOrderNo
                    ?: abort(
                        session,
                        PenguinLifeWasherSessionCopy.START_FAILED,
                        canRetryPay = true,
                    )
            if (!pollUntilTrue(startAttempts, pollDelayMillis) {
                    orderRepository.deviceIsStart(startOrderNo).getOrNull()
                }
            ) {
                abort(
                    session,
                    PenguinLifeWasherSessionCopy.START_FAILED,
                    canRetryPay = true,
                )
            }
            loadDetail(session)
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
            if (!pollUntilTrue(startAttempts, pollDelayMillis) {
                    orderRepository.syncMachine(msgId).getOrNull()
                }
            ) {
                abort(session, PenguinLifeWasherSessionCopy.HEALTH_TIMEOUT)
            }
        }

        private suspend fun loadDetail(session: PenguinLifeWasherSession) {
            val orderId = session.detailOrderId ?: return
            mutableState.value = PenguinLifeWasherSessionState.LoadingOrderDetail(session)
            val detail =
                orderRepository.fetchOrderDetail(orderId).getOrElse { error ->
                    fail(
                        session,
                        error.penguinLifeBusinessMessageOrNull()?.takeIf { it.isNotBlank() }
                            ?: PenguinLifeWasherSessionCopy.DETAIL_FAILED,
                        canRefreshOrder = true,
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

        private fun fail(
            session: PenguinLifeWasherSession?,
            message: String,
            canRetryPay: Boolean = false,
            canRefreshOrder: Boolean = false,
        ) {
            mutableState.value =
                PenguinLifeWasherSessionState.Failed(
                    session = session,
                    message = message,
                    canRetryPay = canRetryPay,
                    canRefreshOrder = canRefreshOrder,
                )
        }

        private fun abort(
            session: PenguinLifeWasherSession?,
            message: String,
            canRetryPay: Boolean = false,
        ): Nothing {
            fail(session, message, canRetryPay)
            throw PaymentAbort()
        }

        private fun <T> Result<T>.orAbort(
            session: PenguinLifeWasherSession?,
            fallback: String,
            canRetryPay: Boolean = false,
        ): T =
            getOrElse { error ->
                abort(
                    session = session,
                    // 业务失败透传服务端原因；传输/解析失败用当前步骤的语境文案。
                    message =
                        error
                            .penguinLifeBusinessMessageOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: fallback,
                    canRetryPay = canRetryPay,
                )
            }

        private companion object {
            const val AUTO_SELECT_PROMOTION = "1"
            const val COMBINED_TRADE_TYPE = 2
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
            .getOrNull()
    val lat = outline?.lat
    val lng = outline?.lng
    return if (lat == null || lng == null) {
        ZERO_LOCATION
    } else {
        lat.toString() to lng.toString()
    }
}

private fun PenguinLifeWasherPayChannel.isUsableAlipay(): Boolean =
    method == ALIPAY_METHOD && useStatus

private const val ALIPAY_METHOD = 13
private val ZERO_LOCATION = "0" to "0"
