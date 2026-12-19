package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.core.logging.OperationTrace
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWaterAfterPay")

/**
 * 静默后付准备：后付渠道 →（可选）积分风控 → 添加渠道 → 定位检查。
 * 不调用 unlock。任一失败整段失败；定位需校验仅提示不拦截。
 */
internal suspend fun runWaterAfterPayQuietPrep(
    deviceRepository: PenguinLifeDeviceRepository,
    facts: PenguinLifeDeviceSessionFacts,
    onNonFatalMessage: (String) -> Unit,
): Result<PenguinLifeWaterQuietPrepOutcome> {
    val afterPayFailure =
        deviceRepository.fetchAfterPayChannels(facts.imei, facts.orgId).exceptionOrNull()
    afterPayFailure?.rethrowIfCancellation()
    val usePointsInPromotions =
        if (afterPayFailure != null) {
            false
        } else if (facts.usePointsDiscount) {
            resolveUsePointsInPromotions(deviceRepository, onNonFatalMessage)
        } else {
            false
        }
    val addChannelFailure =
        if (afterPayFailure == null) {
            deviceRepository
                .addAfterPayChannel(method = AFTER_PAY_CHANNEL_METHOD)
                .exceptionOrNull()
        } else {
            null
        }
    addChannelFailure?.rethrowIfCancellation()
    val locationResult =
        if (afterPayFailure == null && addChannelFailure == null) {
            deviceRepository.isCheckLocation(facts.imei, facts.orgId)
        } else {
            null
        }
    return when {
        afterPayFailure != null -> {
            Result.failure(afterPayFailure)
        }

        addChannelFailure != null -> {
            Result.failure(addChannelFailure)
        }

        else -> {
            val location = checkNotNull(locationResult)
            val locationFailure = location.exceptionOrNull()
            locationFailure?.rethrowIfCancellation()
            if (location.isFailure) {
                Result.failure(locationFailure!!)
            } else {
                if (location.getOrThrow()) {
                    onNonFatalMessage(LOCATION_CHECK_REQUIRED)
                }
                Result.success(PenguinLifeWaterQuietPrepOutcome(usePointsInPromotions))
            }
        }
    }
}

private suspend fun resolveUsePointsInPromotions(
    deviceRepository: PenguinLifeDeviceRepository,
    onNonFatalMessage: (String) -> Unit,
): Boolean =
    deviceRepository.checkUserIsRisk().fold(
        onSuccess = { isRisk ->
            if (isRisk) {
                onNonFatalMessage(POINTS_RISK_FALLBACK)
                false
            } else {
                true
            }
        },
        onFailure = { error ->
            if (error is CancellationException) {
                throw error
            }
            onNonFatalMessage(POINTS_CHECK_FAILED)
            false
        },
    )

private fun Throwable.rethrowIfCancellation() {
    if (this is CancellationException) {
        throw this
    }
}

private const val AFTER_PAY_CHANNEL_METHOD = 15
private const val LOCATION_CHECK_REQUIRED = "需要位置校验"
private const val POINTS_CHECK_FAILED = "积分检查失败，本次不使用积分"
private const val POINTS_RISK_FALLBACK = "积分不可用，本次不使用积分"

private object Settlement {
    const val CREATING_RETRY_MS = 1_500L
    const val CREATING_MAX_RETRIES = 10
    const val ORDER_SYNC_POLL_MS = 1_000L
    const val ORDER_SYNC_MAX_ATTEMPTS = 10
    const val ORDER_STATUS_PAID = 2
    const val ORDER_SYNC_SUCCESS_CODE = "0"
    const val SETTLE_FAILED = "结算失败"
    const val SETTLE_SUCCEEDED = "结算成功"
}

/** 后付结算步：creating（重试取 orderId）→ 已付或 order/sync 轮询至支付成功。 */
internal suspend fun runAfterPaySettlement(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    orderNo: String,
    onNonFatalMessage: (String) -> Unit,
    onFatalMessage: (String) -> Unit,
): Boolean {
    val succeededResult =
        runCatching {
            val creating = createAfterPayWithRetries(waterSyncRepository, orderNo)
            if (creating.orderStatus == Settlement.ORDER_STATUS_PAID) {
                true
            } else {
                pollOrderSyncUntilPaid(
                    waterSyncRepository = waterSyncRepository,
                    orderNo = creating.orderNo.ifBlank { orderNo },
                    payType = creating.payType,
                )
            }
        }
    if (succeededResult.isFailure) {
        val error = succeededResult.exceptionOrNull()
        // 取消必须向上传播：结算被中断不等于结算失败，相位由取消方收尾。
        if (error is CancellationException) {
            throw error
        }
        OperationTrace.failure(log, error, "后付结算失败")
        onFatalMessage(Settlement.SETTLE_FAILED)
        return false
    }
    val succeeded = succeededResult.getOrThrow()
    if (succeeded) {
        onNonFatalMessage(Settlement.SETTLE_SUCCEEDED)
    } else {
        onFatalMessage(Settlement.SETTLE_FAILED)
    }
    return succeeded
}

private suspend fun createAfterPayWithRetries(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    orderNo: String,
): PenguinLifeAfterPayCreatingSnapshot {
    repeat(Settlement.CREATING_MAX_RETRIES) { attempt ->
        val snapshot = waterSyncRepository.createAfterPay(orderNo).getOrThrow()
        if (snapshot.orderId.isNotBlank()) {
            return snapshot
        }
        if (attempt < Settlement.CREATING_MAX_RETRIES - 1) {
            delay(Settlement.CREATING_RETRY_MS)
        }
    }
    error("creating 未返回 orderId")
}

private suspend fun pollOrderSyncUntilPaid(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    orderNo: String,
    payType: String,
): Boolean {
    repeat(Settlement.ORDER_SYNC_MAX_ATTEMPTS) { attempt ->
        val result = waterSyncRepository.orderSync(orderNo = orderNo, payType = payType)
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) {
                throw error
            }
            OperationTrace.failure(log, error, "orderSync 轮询失败")
        }
        val snapshot = result.getOrNull()
        if (snapshot?.code == Settlement.ORDER_SYNC_SUCCESS_CODE) {
            return true
        }
        if (attempt < Settlement.ORDER_SYNC_MAX_ATTEMPTS - 1) {
            delay(Settlement.ORDER_SYNC_POLL_MS)
        }
    }
    return false
}
