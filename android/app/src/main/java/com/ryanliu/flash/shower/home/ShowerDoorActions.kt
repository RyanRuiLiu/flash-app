package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerDoor

/** 喷头整格点击决策（纯函数）：账密对按添加顺序即优先级，分配前看列表选对。 */
internal object ShowerDoorClickActions {
    private const val MINUTE_SECONDS = 60L
    private val activeStates = setOf("waiting", "bathing", "paused")
    private val assignableStates = setOf("free", "selected")

    /**
     * @param door 被点击的喷头。
     * @param doors 当前喷头列表（判断各账密对是否已占用）。
     * @param pairs 账密对（添加顺序）。
     * @param isConfigured 凭据是否齐备。
     * @param deviceOnline 设备是否在线。
     */
    fun resolve(
        door: ShowerDoor,
        doors: List<ShowerDoor>,
        pairs: List<ShowerCredentialPair>,
        isConfigured: Boolean,
        deviceOnline: Boolean,
    ): ShowerDoorClickAction =
        if (assignableStates.contains(door.state)) {
            when {
                !isConfigured -> {
                    ShowerDoorClickAction.ShowUnconfiguredToast
                }

                !deviceOnline -> {
                    ShowerDoorClickAction.None
                }

                else -> {
                    nextFreePair(doors, pairs)?.let { pair ->
                        ShowerDoorClickAction.Assign(pair)
                    } ?: ShowerDoorClickAction.AllPairsBusy
                }
            }
        } else if (activeStates.contains(door.state) && deviceOnline) {
            pairs
                .firstOrNull { pair -> pair.studentId == door.certno }
                ?.let { pair -> ShowerDoorClickAction.Settle(pair) }
                ?: ShowerDoorClickAction.None
        } else {
            ShowerDoorClickAction.None
        }

    /** 优先级：第一个学号没有占用任何喷头的账密对；全部占用时返回 null。 */
    private fun nextFreePair(
        doors: List<ShowerDoor>,
        pairs: List<ShowerCredentialPair>,
    ): ShowerCredentialPair? =
        pairs.firstOrNull { pair ->
            doors.none { candidate ->
                candidate.certno == pair.studentId && activeStates.contains(candidate.state)
            }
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
}

internal sealed interface ShowerDoorClickAction {
    data object ShowUnconfiguredToast : ShowerDoorClickAction

    /** 列表内账密对全部各有占用：无可分配。 */
    data object AllPairsBusy : ShowerDoorClickAction

    data class Assign(
        val pair: ShowerCredentialPair,
    ) : ShowerDoorClickAction

    data class Settle(
        val pair: ShowerCredentialPair,
    ) : ShowerDoorClickAction

    data object None : ShowerDoorClickAction
}
