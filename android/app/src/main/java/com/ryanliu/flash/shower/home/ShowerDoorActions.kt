package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerDoor

/** 喷头整格点击决策（纯函数）：账密对按添加顺序即优先级，分配前看列表选对。 */
internal object ShowerDoorClickActions {
    private const val MINUTE_SECONDS = 60L
    private val activeStates = setOf("waiting", "bathing", "paused")
    private val assignableStates = setOf("free", "selected")
    private val releasableStates = setOf("paused", "waiting")

    /**
     * 占用喷头学号匹配已配置账密对时结算；未匹配的 paused / waiting 喷头补位释放，
     * 释放权限与状态由服务端裁决。
     *
     * @param door 被点击的喷头。
     * @param doors 当前喷头列表（判断各账密对是否已占用）。
     * @param busyStudentIds 分配命令进行中的学号（并行时视作占用）。
     * @param pairs 账密对（添加顺序）。
     * @param isConfigured 凭据是否齐备。
     * @param deviceOnline 设备是否在线。
     */
    fun resolve(
        door: ShowerDoor,
        doors: List<ShowerDoor>,
        busyStudentIds: Set<String>,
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
                    nextFreePair(doors, busyStudentIds, pairs)?.let { pair ->
                        ShowerDoorClickAction.Assign(pair)
                    } ?: ShowerDoorClickAction.AllPairsBusy
                }
            }
        } else if (activeStates.contains(door.state) && deviceOnline) {
            val mine = pairs.firstOrNull { pair -> pair.studentId == door.certno }
            when {
                mine != null -> {
                    ShowerDoorClickAction.Settle(mine)
                }

                releasableStates.contains(door.state) -> {
                    ShowerDoorClickAction.Release
                }

                else -> {
                    ShowerDoorClickAction.None
                }
            }
        } else {
            ShowerDoorClickAction.None
        }

    /** 优先级：第一个学号未占用（列表占用 ∪ 进行中分配）的账密对；全部占用返回 null。 */
    private fun nextFreePair(
        doors: List<ShowerDoor>,
        busyStudentIds: Set<String>,
        pairs: List<ShowerCredentialPair>,
    ): ShowerCredentialPair? =
        pairs.firstOrNull { pair ->
            pair.studentId !in busyStudentIds &&
                doors.none { candidate ->
                    candidate.certno == pair.studentId && activeStates.contains(candidate.state)
                }
        }

    fun showAssignedDuration(state: String): Boolean = activeStates.contains(state)

    /** 门域占用组：waiting / bathing / paused。 */
    fun isOccupiedState(state: String): Boolean = activeStates.contains(state)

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

    data object Release : ShowerDoorClickAction

    data object None : ShowerDoorClickAction
}
