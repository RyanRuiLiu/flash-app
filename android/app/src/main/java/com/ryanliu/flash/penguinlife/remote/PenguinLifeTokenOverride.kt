package com.ryanliu.flash.penguinlife.remote

/**
 * 支付链会话 token 覆盖：经请求 tag 传入（与 [PenguinLifeOrderRisk] 同模式），
 * 拦截器据此替换 sign/orderRiskSign 明文与 Authorization 的 token，body token 由远端数据源覆盖。
 */
data class PenguinLifeTokenOverride(
    val token: String,
)
