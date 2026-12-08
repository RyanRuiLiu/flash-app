package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.xinghuo.core.XinghuoSession
import com.ryanliu.flash.xinghuo.core.XinghuoSessionHolder
import com.ryanliu.flash.xinghuo.data.source.local.XinghuoLocalDataSource
import com.ryanliu.flash.xinghuo.remote.XinghuoApiConfig
import com.ryanliu.flash.xinghuo.remote.XinghuoEnvelope
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import java.io.IOException
import java.security.GeneralSecurityException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("XinghuoRepositoryImpl")

/** 星火助手仓库实现：本地登录信息 SSOT 与远端登录、会话续期。 */
@Singleton
class XinghuoRepositoryImpl
    @Inject
    constructor(
        private val local: XinghuoLocalDataSource,
        private val remote: XinghuoRemoteDataSource,
        private val sessionHolder: XinghuoSessionHolder,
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
                    token
                }.fold(
                    // 持久化是挂起点，移出 mapCatching：其捕获会吞掉取消异常。
                    onSuccess = { token ->
                        try {
                            local.saveLogin(
                                XinghuoSession(token = token, account = trimmedAccount),
                                password,
                            )
                            Result.success(Unit)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: IOException) {
                            Result.failure(error)
                        } catch (error: GeneralSecurityException) {
                            Result.failure(error)
                        }
                    },
                    onFailure = { Result.failure(it) },
                )
        }

        override suspend fun logout() {
            local.clearAuth()
        }

        override suspend fun ensureSessionToken(): Result<String> {
            val current = sessionHolder.session.token
            val credentials = if (current.isBlank()) local.storedCredentials() else null
            return when {
                current.isNotBlank() -> {
                    Result.success(current)
                }

                credentials == null -> {
                    Result.failure(IllegalStateException(NOT_LOGGED_IN_MESSAGE))
                }

                else -> {
                    OperationTrace.run(log, "xinghuo-token-refresh") {
                        val result =
                            login(credentials.first, credentials.second)
                                .map { sessionHolder.session.token }
                        result.fold(
                            onSuccess = { success("xinghuo token refreshed") },
                            onFailure = { error ->
                                failure(error, "xinghuo token refresh failed")
                            },
                        )
                        result
                    }
                }
            }
        }

        private fun XinghuoEnvelope.decodeToken(): String =
            (data as? JsonObject)?.get(XinghuoApiConfig.FIELD_TOKEN)?.asStringOrNull().orEmpty()
    }

/** JSON 字符串取值；JSON null 视为缺失返回 null。 */
private fun kotlinx.serialization.json.JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private const val LOGIN_NO_TOKEN_MESSAGE = "登录失败，请重试"
private const val NOT_LOGGED_IN_MESSAGE = "星火助手未登录"
