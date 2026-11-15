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

@Singleton
class XinghuoRepositoryImpl
    @Inject
    constructor(
        private val local: XinghuoLocalDataSource,
        private val remote: XinghuoRemoteDataSource,
    ) : XinghuoRepository {
        override val settings: StateFlow<XinghuoSettingsState> = local.settings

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
