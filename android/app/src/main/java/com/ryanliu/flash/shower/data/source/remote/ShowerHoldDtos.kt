package com.ryanliu.flash.shower.data.source.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 延长服务（hold）现状：服务端 HoldStatus 原样字段。
 *
 * `hold_offset_s` 为 null 且 `arming_deadline` 为空串 = 意图已登记、尚未施加；
 * `arming_deadline` 非空 = 已布防。
 */
@Serializable
internal data class ShowerHoldStatusDto(
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("hold_source") val holdSource: String = "",
    @SerialName("hold_started_at") val holdStartedAt: String = "",
    @SerialName("hold_offset_s") val holdOffsetS: Long? = null,
    @SerialName("arming_deadline") val armingDeadline: String = "",
    val total: Int = 0,
    @SerialName("reassigned_count") val reassignedCount: Int = 0,
    val pending: List<ShowerHoldPendingDto> = emptyList(),
    @SerialName("past_close") val pastClose: Boolean = false,
    val idle: Boolean = false,
)

/** 施加时待补分配的门。 */
@Serializable
internal data class ShowerHoldPendingDto(
    @SerialName("door_no") val doorNo: Int = 0,
    @SerialName("cert_no") val certNo: String = "",
)

/** resume 端点响应：未 hold 时服务端返回 resumed=false（幂等）。 */
@Serializable
internal data class ShowerHoldResumeDto(
    @SerialName("resumed") val resumed: Boolean = false,
)
