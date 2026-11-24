package com.ryanliu.flash.shower.data.source.remote

import kotlinx.serialization.Serializable

/**
 * 延长服务（hold）现状：仅取 `state` 判据（pending / arming / applied）。
 *
 * 服务端其余字段未参与展示；解析配置忽略未知字段。
 */
@Serializable
internal data class ShowerHoldStatusDto(
    val state: String,
)

/** resume 的成功报告：仅取 `outcome`（resumed / cancelled / not-holding）；失败走 problem+json。 */
@Serializable
internal data class ShowerHoldResumeDto(
    val outcome: String,
)
