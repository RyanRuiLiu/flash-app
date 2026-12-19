package com.ryanliu.flash.shower.data

import kotlinx.serialization.Serializable

/**
 * 浴室模块的 Ryan Liu 账号会话：访问令牌、刷新令牌与账号展示信息。
 *
 * 令牌由 Ryan Liu 账号中心签发；账号名称来自资源服务器 `/api/v1/auth/me`，
 * 客户端不自行解析或信任 ID Token 中的身份声明。
 */
@Serializable
data class ShowerAuthSession(
    val accessToken: String = "",
    val refreshToken: String = "",
    val subject: String = "",
    val username: String = "",
    val name: String = "",
) {
    /** 是否持有完整会话；访问令牌与刷新令牌均非空白才视为已登录。 */
    val isLoggedIn: Boolean
        get() = accessToken.isNotBlank() && refreshToken.isNotBlank()

    /** 设置页展示的账号文案：昵称（用户名）；仅任一字段缺失时展示可用值。 */
    val accountLabel: String
        get() =
            when {
                name.isNotBlank() && username.isNotBlank() -> "$name（$username）"
                name.isNotBlank() -> name
                else -> username
            }
}
