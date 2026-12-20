package com.ryanliu.flash.shower.home

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.isWaterAuthorized

/** 喷头 state 功能色：Tailwind 600（浅）/ 400（深）。 */
object ShowerDoorStateColors {
    private val lightByState: Map<String, Color> =
        mapOf(
            "free" to Color(0xFF16A34A),
            "selected" to Color(0xFF9333EA),
            "waiting" to Color(0xFF2563EB),
            "bathing" to Color(0xFFDA7D06),
            "paused" to Color(0xFFEA580C),
            "repair" to Color(0xFF6B7280),
            "disabled" to Color(0xFF6B7280),
        )

    private val darkByState: Map<String, Color> =
        mapOf(
            "free" to Color(0xFF4ADE80),
            "selected" to Color(0xFFC084FC),
            "waiting" to Color(0xFF60A5FA),
            "bathing" to Color(0xFFFBC122),
            "paused" to Color(0xFFFB923C),
            "repair" to Color(0xFF9CA3AF),
            "disabled" to Color(0xFF9CA3AF),
        )

    fun color(
        state: String,
        darkTheme: Boolean,
    ): Color =
        (if (darkTheme) darkByState else lightByState)[state]
            ?: (if (darkTheme) darkByState else lightByState).getValue("disabled")
}

@Composable
internal fun showerDoorStateColor(state: String): Color =
    ShowerDoorStateColors.color(state = state, darkTheme = isSystemInDarkTheme())

/** 内容槽相位（Loading / 文案 / 网格）。 */
internal sealed interface ShowerStatusContentPhase {
    data object Loading : ShowerStatusContentPhase

    data class Message(
        val text: String,
    ) : ShowerStatusContentPhase

    data object Grid : ShowerStatusContentPhase
}

/** 命令进行中的单格圆环展示：进行中格转不确定弧，其余格不受影响。 */
internal object ShowerDoorInFlightPresentation {
    const val IN_FLIGHT_CONTENT_DESCRIPTION_SUFFIX = "正在处理"
}

/** 单格圆环中不随时间变化的视觉参数。 */
internal data class ShowerDoorCellChrome(
    val stateColor: androidx.compose.ui.graphics.Color,
    val legendLabel: String,
    val isMine: Boolean,
    val showWaterStroke: Boolean,
    val showIndeterminate: Boolean,
    val clickEnabled: Boolean,
    val showAssignedDuration: Boolean,
    val isPending: Boolean,
    val isWaterPending: Boolean,
)

/** 单格圆环的完整视觉参数（门域事实 + 命令/水控叠加态），纯函数推导可单测。 */
internal data class ShowerDoorCellVisual(
    val stateColor: androidx.compose.ui.graphics.Color,
    val progress: Float,
    val legendLabel: String,
    val assignedDuration: Long,
    val isMine: Boolean,
    val showWaterStroke: Boolean,
    val showIndeterminate: Boolean,
    val clickEnabled: Boolean,
    val contentDescription: String,
)

internal object ShowerDoorCellPresentation {
    /** 推导不随时间变化的单格视觉参数（状态色、描边、可点击性与命令进行中标记）。 */
    fun resolveChrome(
        door: ShowerDoor,
        credentialPairs: List<com.ryanliu.flash.shower.data.ShowerCredentialPair>,
        pendingDoorNos: Set<Int>,
        waterPendingDoorNos: Set<Int>,
        waterBoardStatuses: Map<Int, Int>,
        stateColor: androidx.compose.ui.graphics.Color,
    ): ShowerDoorCellChrome {
        val isPending = door.doorNo in pendingDoorNos
        val isWaterPending = door.doorNo in waterPendingDoorNos
        val isMine =
            door.certno.isNotBlank() &&
                credentialPairs.any { pair -> pair.studentId == door.certno }
        val waterAuthorized = isWaterAuthorized(waterBoardStatuses[door.doorNo])
        val showWaterStroke =
            waterAuthorized && !isMine && !ShowerDoorClickActions.isOccupiedState(door.state)
        return ShowerDoorCellChrome(
            stateColor = stateColor,
            legendLabel = ShowerDoorStatePresentation.legendLabel(state = door.state),
            isMine = isMine,
            showWaterStroke = showWaterStroke,
            showIndeterminate = isPending || isWaterPending,
            clickEnabled = !isPending && !isWaterPending,
            showAssignedDuration = ShowerDoorClickActions.showAssignedDuration(door.state),
            isPending = isPending,
            isWaterPending = isWaterPending,
        )
    }

    /** 推导依赖服务端当前秒的无障碍描述。 */
    fun resolveContentDescription(
        door: ShowerDoor,
        chrome: ShowerDoorCellChrome,
        serverNowSeconds: Long,
    ): String =
        buildString {
            append("${door.doorNo}号，${chrome.legendLabel}")
            if (chrome.showAssignedDuration) {
                append("，分配")
                append(
                    ShowerDoorClickActions.formatDuration(
                        ShowerDoorClickActions.assignedDurationSeconds(
                            door,
                            serverNowSeconds,
                        ),
                    ),
                )
            }
            if (chrome.isPending || chrome.isWaterPending) {
                append("，")
                append(ShowerDoorInFlightPresentation.IN_FLIGHT_CONTENT_DESCRIPTION_SUFFIX)
            }
        }

    /**
     * 单格视觉推导（纯函数）。
     *
     * @param door 喷头门域快照。
     * @param serverNowSeconds 服务端当前秒。
     * @param credentialPairs 账密对列表（「我们的」判据）。
     * @param pendingDoorNos 命令进行中的喷头号集合。
     * @param waterPendingDoorNos 水控命令进行中的喷头号集合。
     * @param waterBoardStatuses 读板结果（doorNo → status 原始字节）。
     * @param stateColor 该格状态色（由调用方按深浅色主题解析）。
     */
    fun resolveCell(
        door: ShowerDoor,
        serverNowSeconds: Long,
        credentialPairs: List<com.ryanliu.flash.shower.data.ShowerCredentialPair>,
        pendingDoorNos: Set<Int>,
        waterPendingDoorNos: Set<Int>,
        waterBoardStatuses: Map<Int, Int>,
        stateColor: androidx.compose.ui.graphics.Color,
    ): ShowerDoorCellVisual {
        val chrome =
            resolveChrome(
                door = door,
                credentialPairs = credentialPairs,
                pendingDoorNos = pendingDoorNos,
                waterPendingDoorNos = waterPendingDoorNos,
                waterBoardStatuses = waterBoardStatuses,
                stateColor = stateColor,
            )
        return ShowerDoorCellVisual(
            stateColor = chrome.stateColor,
            progress = ShowerDoorStatePresentation.progressFraction(door, serverNowSeconds),
            legendLabel = chrome.legendLabel,
            assignedDuration =
                ShowerDoorClickActions.assignedDurationSeconds(door, serverNowSeconds),
            isMine = chrome.isMine,
            showWaterStroke = chrome.showWaterStroke,
            showIndeterminate = chrome.showIndeterminate,
            clickEnabled = chrome.clickEnabled,
            contentDescription = resolveContentDescription(door, chrome, serverNowSeconds),
        )
    }
}

internal object ShowerDoorStatePresentation {
    /** UI 进度条满格对应的分配时长（秒）。 */
    const val DISPLAY_CAP_SECONDS: Long = 20 * 60

    const val FAILURE_MESSAGE = "加载失败"
    const val DEVICE_OFFLINE_MESSAGE = "设备离线"
    const val EMPTY_DOORS_MESSAGE = "暂无喷头"

    fun resolveLoadingActive(
        isLiveRefreshInFlight: Boolean,
        liveRefreshFailed: Boolean,
        hasCompletedLiveRefresh: Boolean,
    ): Boolean =
        isLiveRefreshInFlight ||
            (!liveRefreshFailed && !hasCompletedLiveRefresh)

    fun resolveContentPhase(
        liveRefreshFailed: Boolean,
        hasCompletedLiveRefresh: Boolean,
        isLiveRefreshInFlight: Boolean,
        deviceOnline: Boolean,
        doors: List<ShowerDoor>,
    ): ShowerStatusContentPhase =
        when {
            resolveLoadingActive(
                isLiveRefreshInFlight = isLiveRefreshInFlight,
                liveRefreshFailed = liveRefreshFailed,
                hasCompletedLiveRefresh = hasCompletedLiveRefresh,
            ) -> {
                ShowerStatusContentPhase.Loading
            }

            liveRefreshFailed -> {
                ShowerStatusContentPhase.Message(text = FAILURE_MESSAGE)
            }

            !deviceOnline -> {
                ShowerStatusContentPhase.Message(text = DEVICE_OFFLINE_MESSAGE)
            }

            doors.isEmpty() -> {
                ShowerStatusContentPhase.Message(text = EMPTY_DOORS_MESSAGE)
            }

            else -> {
                ShowerStatusContentPhase.Grid
            }
        }

    fun legendLabel(state: String): String =
        when (state) {
            "free" -> "空闲"
            "selected" -> "已选"
            "waiting" -> "待开"
            "bathing" -> "淋浴"
            "paused" -> "暂停"
            "repair" -> "维修"
            "disabled" -> "停用"
            else -> state
        }

    /** 圆环进度 `[0, 1]`；仅活跃态且 `open_time > 0` 时有值。 */
    fun progressFraction(
        door: ShowerDoor,
        serverNowSeconds: Long,
    ): Float {
        if (!ShowerDoorClickActions.showAssignedDuration(door.state) || door.openTime <= 0L) {
            return 0f
        }
        val elapsed = ShowerDoorClickActions.assignedDurationSeconds(door, serverNowSeconds)
        return (elapsed.toFloat() / DISPLAY_CAP_SECONDS).coerceIn(0f, 1f)
    }
}
