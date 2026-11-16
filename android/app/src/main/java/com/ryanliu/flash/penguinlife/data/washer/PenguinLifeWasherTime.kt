package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.penguinlife.data.parseWaterCreateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.Serializable

/** 解析服务端 `yyyy-MM-dd HH:mm:ss` 完成时间为 epoch millis。 */
internal fun penguinLifeWasherParseCompleteTime(raw: String?): Long? =
    parseWaterCreateTime(raw)
        ?.atZone(ZoneId.systemDefault())
        ?.toInstant()
        ?.toEpochMilli()

/** 本地倒计时文案 `mm:ss`；无完成时间或已到期返回 `00:00`。 */
internal fun penguinLifeWasherRemainingText(
    completeTimeEpochMs: Long?,
    nowEpochMs: Long,
): String? {
    if (completeTimeEpochMs == null) {
        return null
    }
    val totalSeconds =
        ((completeTimeEpochMs - nowEpochMs).coerceAtLeast(0L)) / MILLIS_PER_SECOND
    val minutes = totalSeconds / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L

/** `trade/device/find_fault` 成功信封 `data`；官方语义以 `ifFault` 判定故障。 */
@Serializable
internal data class PenguinLifeWasherDeviceFaultDto(
    val faultDesc: String? = null,
    val solution: String? = null,
    val ifFault: Boolean? = null,
)
