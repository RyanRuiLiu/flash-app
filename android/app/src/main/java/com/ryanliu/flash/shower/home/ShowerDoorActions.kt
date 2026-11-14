package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerDoor

/** 喷头整格点击决策（纯函数）。 */
internal object ShowerDoorClickActions {
    private const val MINUTE_SECONDS = 60L
    private val activeStates = setOf("waiting", "bathing", "paused")
    private val assignableStates = setOf("free", "selected")

    fun resolve(
        door: ShowerDoor,
        studentId: String,
        isConfigured: Boolean,
        deviceOnline: Boolean,
    ): ShowerDoorClickAction =
        if (assignableStates.contains(door.state)) {
            when {
                !isConfigured -> ShowerDoorClickAction.ShowUnconfiguredToast
                !deviceOnline || studentId.isBlank() -> ShowerDoorClickAction.None
                else -> ShowerDoorClickAction.Assign(doorId = door.doorNo)
            }
        } else if (canSettle(door, studentId, deviceOnline)) {
            ShowerDoorClickAction.Settle
        } else {
            ShowerDoorClickAction.None
        }

    fun statusLabel(state: String): String =
        when (state) {
            "repair" -> "维修中"
            "disabled" -> "已禁用"
            "bathing" -> "淋浴中"
            "paused" -> "已暂停"
            "waiting" -> "待开"
            "selected" -> "已选中"
            "free" -> "空闲"
            else -> state
        }

    fun showAssignedDuration(state: String): Boolean = activeStates.contains(state)

    /** 时长读屏文案：超过一分钟按「X分Y秒」，否则「Y秒」。 */
    fun formatDuration(totalSeconds: Long): String =
        if (totalSeconds >= MINUTE_SECONDS) {
            "${totalSeconds / MINUTE_SECONDS}分${totalSeconds % MINUTE_SECONDS}秒"
        } else {
            "${totalSeconds}秒"
        }

    fun assignedDurationSeconds(
        door: ShowerDoor,
        serverNowSeconds: Long,
    ): Long {
        if (!showAssignedDuration(door.state) || door.openTime <= 0L) {
            return 0L
        }
        return (serverNowSeconds - door.openTime).coerceAtLeast(0L)
    }

    fun bathDurationSeconds(
        door: ShowerDoor,
        serverNowSeconds: Long,
    ): Long =
        when (door.state) {
            "bathing" -> {
                if (door.inTime <= 0L) {
                    door.bathTime.toLong().coerceAtLeast(0L)
                } else {
                    (door.bathTime.toLong() + (serverNowSeconds - door.inTime)).coerceAtLeast(0L)
                }
            }

            "paused" -> {
                door.bathTime.toLong().coerceAtLeast(0L)
            }

            else -> {
                0L
            }
        }

    fun pauseDurationSeconds(
        door: ShowerDoor,
        serverNowSeconds: Long,
    ): Long {
        if (door.state != "paused" || door.closeTime <= 0L) {
            return 0L
        }
        return (serverNowSeconds - door.closeTime).coerceAtLeast(0L)
    }

    private fun canSettle(
        door: ShowerDoor,
        studentId: String,
        deviceOnline: Boolean,
    ): Boolean {
        if (!deviceOnline || studentId.isBlank()) {
            return false
        }
        return door.certno == studentId && activeStates.contains(door.state)
    }
}

internal sealed interface ShowerDoorClickAction {
    data object ShowUnconfiguredToast : ShowerDoorClickAction

    data class Assign(
        val doorId: Int,
    ) : ShowerDoorClickAction

    data object Settle : ShowerDoorClickAction

    data object None : ShowerDoorClickAction
}
