package com.ryanliu.flash.xinghuo.data

import kotlinx.coroutines.flow.StateFlow

/** 星火助手本地配置与会话 SSOT 的唯一仓库入口。 */
interface XinghuoRepository {
    /** 本地配置（开关）与当前会话；hydrate 后立刻持有当前值。 */
    val settings: StateFlow<XinghuoSettingsState>

    /** 切换启用开关（持久化）。 */
    suspend fun setEnabled(enabled: Boolean)

    /** 账密登录：成功后持久化登录信息与会话。 */
    suspend fun login(
        account: String,
        password: String,
    ): Result<Unit>

    /** 退出登录：清除本地登录信息；服务端无注销接口，token 不作废。 */
    suspend fun logout()

    /** 确保可用会话 token：有则复用；无凭据报未登录；有凭据自动重登。失败 message 为用户文案。 */
    suspend fun ensureSessionToken(): Result<String>

    /** 强制以已存账密重新登录并返回新 token；用于请求明确返回未登录的场景。 */
    suspend fun refreshSessionToken(): Result<String>
}
