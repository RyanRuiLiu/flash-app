package com.ryanliu.flash.penguinlife.data

/** 出水轮询单次判据。 */
sealed interface PenguinLifeWaterSyncPollDecision {
    /** `data == null`：立即再 sync。 */
    data object ContinueImmediate : PenguinLifeWaterSyncPollDecision

    /** 未到结算态：1.5s 后再 sync。 */
    data object ContinueAfterDelay : PenguinLifeWaterSyncPollDecision

    /** 结算态且无用量：提示「使用结束」→ 空闲。 */
    data object UsageEnded : PenguinLifeWaterSyncPollDecision

    /** 结算态且有用量、identify 非空：进入后付结算。 */
    data class ReadyToSettle(
        val orderNo: String,
    ) : PenguinLifeWaterSyncPollDecision

    /** `status == 6`：设备故障。 */
    data object DeviceFault : PenguinLifeWaterSyncPollDecision
}

/** `machine/msg/sync` 的开阀成功判据：state=ok 或 code=05。 */
internal fun isMsgSyncSuccess(
    state: String?,
    code: String?,
): Boolean = state?.equals("ok", ignoreCase = true) == true || code == MSG_SYNC_OPEN_CODE

private const val MSG_SYNC_OPEN_CODE = "05"

/** unlock body `promotions` JSON；积分抵扣开=第三项 `8`，关=`-8`。 */
internal fun buildWaterUnlockPromotionsJson(usePointsInPromotions: Boolean): String {
    val thirdType = if (usePointsInPromotions) "8" else "-8"
    return "[" +
        """{"promotionType":"-6"},""" +
        """{"promotionType":"-7"},""" +
        """{"promotionType":"$thirdType"}""" +
        "]"
}

internal fun PenguinLifeWaterSyncSnapshot.isSettleWithCharge(): Boolean {
    val status = status ?: return false
    val amountPositive = (amount?.toDoubleOrNull() ?: 0.0) > 0.0
    return (status == STATUS_SETTLE_A || status == STATUS_SETTLE_B) &&
        amountPositive &&
        !identify.isNullOrBlank()
}

private const val STATUS_SETTLE_A = 3
private const val STATUS_SETTLE_B = 5
private const val STATUS_FAULT = 6

/** 单次 `water/sync` 快照 → 判据。 */
internal fun evaluateWaterSyncPoll(
    snapshot: PenguinLifeWaterSyncSnapshot?,
): PenguinLifeWaterSyncPollDecision =
    when {
        snapshot == null -> {
            PenguinLifeWaterSyncPollDecision.ContinueImmediate
        }

        snapshot.status == STATUS_FAULT -> {
            PenguinLifeWaterSyncPollDecision.DeviceFault
        }

        snapshot.isSettleWithCharge() -> {
            PenguinLifeWaterSyncPollDecision.ReadyToSettle(
                orderNo = snapshot.identify!!.trim(),
            )
        }

        snapshot.status == STATUS_SETTLE_A || snapshot.status == STATUS_SETTLE_B -> {
            PenguinLifeWaterSyncPollDecision.UsageEnded
        }

        else -> {
            PenguinLifeWaterSyncPollDecision.ContinueAfterDelay
        }
    }
