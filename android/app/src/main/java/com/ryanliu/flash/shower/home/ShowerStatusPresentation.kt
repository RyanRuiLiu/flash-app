package com.ryanliu.flash.shower.home

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.ryanliu.flash.shower.data.ShowerDoor

/** 喷头 state 功能色：Tailwind 600（浅）/ 400（深）。 */
object ShowerDoorStateColors {
    private val lightByState: Map<String, Color> =
        mapOf(
            "free" to Color(0xFF16A34A),
            "selected" to Color(0xFF0D9488),
            "waiting" to Color(0xFF2563EB),
            "bathing" to Color(0xFFDA7D06),
            "paused" to Color(0xFFEA580C),
            "repair" to Color(0xFF6B7280),
            "disabled" to Color(0xFF6B7280),
        )

    private val darkByState: Map<String, Color> =
        mapOf(
            "free" to Color(0xFF4ADE80),
            "selected" to Color(0xFF2DD4BF),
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

/** 命令进行中圆环展示（目标动效 + 其余弱化；原版 RemoteShowerDoorInFlightPresentation 对齐）。 */
internal object ShowerDoorInFlightPresentation {
    const val DIMMED_STATE_ALPHA = 0.4f
    const val IN_FLIGHT_CONTENT_DESCRIPTION_SUFFIX = "正在处理"

    /** 单格圆环在命令进行中的视觉模式。 */
    internal enum class RingMode {
        Normal,
        PendingTarget,
        DimmedPeer,
    }

    /**
     * @param isCommandInFlight 是否有进行中的 assign/settle。
     * @param pendingDoorNo 被点击喷头号；无网络命令时为 null。
     * @param doorNo 当前格喷头号。
     */
    fun ringMode(
        isCommandInFlight: Boolean,
        pendingDoorNo: Int?,
        doorNo: Int,
    ): RingMode =
        when {
            !isCommandInFlight -> RingMode.Normal
            pendingDoorNo == doorNo -> RingMode.PendingTarget
            else -> RingMode.DimmedPeer
        }

    /**
     * 圆环分层色：在 [stateColor] 已有 alpha（含弱化）上再乘 [layerAlpha]，
     * **MUST NOT** 用 `copy(alpha = layerAlpha)` 覆盖，否则弱化会被轨线/淡填冲掉。
     */
    fun paintColor(
        stateColor: Color,
        layerAlpha: Float,
    ): Color =
        stateColor.copy(
            alpha = (stateColor.alpha * layerAlpha.coerceIn(0f, 1f)).coerceIn(0f, 1f),
        )

    /**
     * @param baseColor 该格 API 状态色（未弱化）。
     * @param mode 圆环视觉模式。
     */
    fun ringStateColor(
        baseColor: Color,
        mode: RingMode,
    ): Color =
        when (mode) {
            RingMode.DimmedPeer -> baseColor.copy(alpha = DIMMED_STATE_ALPHA)
            RingMode.Normal, RingMode.PendingTarget -> baseColor
        }
}

internal object ShowerDoorStatePresentation {
    /** UI 进度条满格对应的分配时长（秒）。 */
    const val DISPLAY_CAP_SECONDS: Long = 20 * 60

    const val STATUS_PLACEHOLDER_TEXT = "—"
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
                ShowerStatusContentPhase.Message(text = STATUS_PLACEHOLDER_TEXT)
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
