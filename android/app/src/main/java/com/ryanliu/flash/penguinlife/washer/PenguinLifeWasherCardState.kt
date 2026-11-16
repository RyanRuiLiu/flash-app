package com.ryanliu.flash.penguinlife.washer

import com.ryanliu.flash.penguinlife.data.LABEL_IDLE
import com.ryanliu.flash.penguinlife.data.LABEL_IN_USE
import com.ryanliu.flash.penguinlife.data.LABEL_LOAD_FAILURE
import com.ryanliu.flash.penguinlife.data.PenguinLifeWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrder
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCopy
import com.ryanliu.flash.penguinlife.data.washer.penguinLifeWasherRemainingText

/** 主页洗衣机卡片的文案与动作。 */
internal data class PenguinLifeWasherCardState(
    val valueText: String,
    val action: PenguinLifeWasherCardAction,
)

/** 主页洗衣机卡片动作。 */
internal sealed interface PenguinLifeWasherCardAction {
    data object None : PenguinLifeWasherCardAction

    data object OpenDevice : PenguinLifeWasherCardAction

    data class Message(
        val text: String,
    ) : PenguinLifeWasherCardAction
}

/**
 * 洗衣机卡片状态纯函数。
 *
 * @param entry 设备状态条目；details 未完成或失败时为 null。
 * @param runningOrder 服务端查到的当前用户运行中订单。
 * @param isLoggedIn 胖乖生活登录态。
 * @param nowEpochMs 当前时间，用于剩余倒计时。
 */
internal fun penguinLifeWasherCardState(
    entry: PenguinLifeWasherStatusEntry?,
    runningOrder: PenguinLifeWasherRunningOrder?,
    isLoggedIn: Boolean,
    nowEpochMs: Long,
): PenguinLifeWasherCardState =
    when {
        // 设备状态加载失败（details 无结果）：与故障/离线同权重的中性状态词。
        entry == null -> {
            PenguinLifeWasherCardState(
                valueText = LABEL_LOAD_FAILURE,
                action = PenguinLifeWasherCardAction.None,
            )
        }

        !entry.isWasherCategory -> {
            PenguinLifeWasherCardState(
                valueText = entry.label,
                action = PenguinLifeWasherCardAction.None,
            )
        }

        !isLoggedIn -> {
            PenguinLifeWasherCardState("未登录", PenguinLifeWasherCardAction.None)
        }

        runningOrder != null -> {
            runningState(runningOrder, nowEpochMs)
        }

        else -> {
            idleState(entry)
        }
    }

private fun runningState(
    runningOrder: PenguinLifeWasherRunningOrder,
    nowEpochMs: Long,
): PenguinLifeWasherCardState {
    if (runningOrder.faultSolution != null) {
        return PenguinLifeWasherCardState(
            PenguinLifeWasherSessionCopy.WASHER_FAULT,
            PenguinLifeWasherCardAction.None,
        )
    }
    val remaining = penguinLifeWasherRemainingText(runningOrder.completeTimeEpochMs, nowEpochMs)
    return if (remaining != null) {
        PenguinLifeWasherCardState(remaining, PenguinLifeWasherCardAction.None)
    } else {
        PenguinLifeWasherCardState(LABEL_IN_USE, PenguinLifeWasherCardAction.None)
    }
}

private fun idleState(entry: PenguinLifeWasherStatusEntry): PenguinLifeWasherCardState =
    when (entry.label) {
        LABEL_IDLE -> {
            if (entry.imei.isNullOrBlank()) {
                PenguinLifeWasherCardState(
                    valueText = LABEL_IDLE,
                    action =
                        PenguinLifeWasherCardAction.Message(
                            PenguinLifeWasherSessionCopy.MISSING_IMEI,
                        ),
                )
            } else {
                PenguinLifeWasherCardState(LABEL_IDLE, PenguinLifeWasherCardAction.OpenDevice)
            }
        }

        else -> {
            PenguinLifeWasherCardState(entry.label, PenguinLifeWasherCardAction.None)
        }
    }
