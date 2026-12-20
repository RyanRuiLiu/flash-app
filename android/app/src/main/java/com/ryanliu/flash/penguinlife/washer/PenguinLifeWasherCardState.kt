package com.ryanliu.flash.penguinlife.washer

import com.ryanliu.flash.penguinlife.data.LABEL_IDLE
import com.ryanliu.flash.penguinlife.data.LABEL_IN_USE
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
        entry != null && !entry.isWasherCategory -> {
            PenguinLifeWasherCardState(
                valueText = entry.label,
                action = PenguinLifeWasherCardAction.None,
            )
        }

        !isLoggedIn -> {
            PenguinLifeWasherCardState("未登录", PenguinLifeWasherCardAction.None)
        }

        // 运行中订单是账号维度的权威状态：设备短状态缺失（含未在本地登记的外部订单机台）仍展示倒计时。
        runningOrder != null -> {
            runningState(runningOrder, nowEpochMs)
        }

        // 设备状态加载失败且无运行单：数值槽回落「—」占位。
        entry == null -> {
            PenguinLifeWasherCardState(
                valueText = "—",
                action = PenguinLifeWasherCardAction.None,
            )
        }

        else -> {
            idleState(entry)
        }
    }

private fun runningState(
    runningOrder: PenguinLifeWasherRunningOrder,
    nowEpochMs: Long,
): PenguinLifeWasherCardState {
    val faultText = runningOrder.faultText?.trim()?.takeIf { text -> text.isNotEmpty() }
    if (faultText != null) {
        return PenguinLifeWasherCardState(
            faultText,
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
