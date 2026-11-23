package com.ryanliu.flash.shower.data.source.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 延长服务（hold）现状：服务端 HoldStatus 原样字段。
 *
 * `state` 是唯一状态判据：`pending` 未施加、`arming` 布防已写入待拨钟、
 * `applied` 已施加。`resume_at` 仅 applied 有值。
 */
@Serializable
internal data class ShowerHoldStatusDto(
    @SerialName("device_id") val deviceId: String = "",
    val state: String,
    @SerialName("hold_source") val holdSource: String = "",
    @SerialName("hold_started_at") val holdStartedAt: String = "",
    @SerialName("hold_offset_s") val holdOffsetS: Long? = null,
    @SerialName("resume_at") val resumeAt: String = "",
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

/** resume 的成功报告；失败走 problem+json，不在此 DTO。 */
@Serializable
internal data class ShowerHoldResumeDto(
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("previous_state") val previousState: String? = null,
    val outcome: String,
    @SerialName("clock_restored") val clockRestored: Boolean = false,
)
