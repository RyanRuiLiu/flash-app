package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.xinghuo.core.XinghuoSession
import com.ryanliu.flash.xinghuo.data.source.local.XinghuoLocalDataSource
import com.ryanliu.flash.xinghuo.remote.XinghuoApiConfig
import com.ryanliu.flash.xinghuo.remote.XinghuoEnvelope
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 星火助手本地配置与会话 SSOT 的唯一仓库入口。 */
interface XinghuoRepository {
    /** 本地配置（开关）与当前会话；hydrate 后立刻持有当前值。 */
    val settingsState: StateFlow<XinghuoSettingsState>

    /** 切换启用开关（持久化）。 */
    suspend fun setEnabled(enabled: Boolean)

    /** 账密登录：成功后持久化登录信息与会话。 */
    suspend fun login(
        account: String,
        password: String,
    ): Result<Unit>

    /** 退出登录：清除本地登录信息；服务端无注销接口，token 不作废。 */
    suspend fun logout()
}

@Singleton
class XinghuoRepositoryImpl
    @Inject
    constructor(
        private val local: XinghuoLocalDataSource,
        private val remote: XinghuoRemoteDataSource,
    ) : XinghuoRepository {
        override val settingsState: StateFlow<XinghuoSettingsState> = local.settingsState

        override suspend fun setEnabled(enabled: Boolean) {
            local.saveEnabled(enabled)
        }

        override suspend fun login(
            account: String,
            password: String,
        ): Result<Unit> {
            val trimmedAccount = account.trim()
            return remote
                .login(trimmedAccount, password)
                .mapCatching { envelope ->
                    envelope.requireOk()
                    val token = envelope.decodeToken()
                    if (token.isBlank()) {
                        throw IllegalStateException(LOGIN_NO_TOKEN_MESSAGE)
                    }
                    local.saveLogin(
                        XinghuoSession(token = token, account = trimmedAccount),
                        password,
                    )
                }
        }

        override suspend fun logout() {
            local.clearAuth()
        }

        private fun XinghuoEnvelope.decodeToken(): String =
            (data as? JsonObject)?.get(XinghuoApiConfig.FIELD_TOKEN)?.asStringOrNull().orEmpty()
    }

/** JSON 字符串取值；JSON null 视为缺失返回 null。 */
private fun kotlinx.serialization.json.JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private const val LOGIN_NO_TOKEN_MESSAGE = "登录失败，请重试"
