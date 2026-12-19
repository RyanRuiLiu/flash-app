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
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
        private val authMutex = Mutex()
        private val authGeneration = AtomicLong(0)

        override val settings: StateFlow<XinghuoSettingsState> = local.settings

        override suspend fun setEnabled(enabled: Boolean) {
            local.saveEnabled(enabled)
        }

        override suspend fun login(
            account: String,
            password: String,
        ): Result<Unit> =
            authMutex.withLock {
                val generation = authGeneration.incrementAndGet()
                loginLocked(account.trim(), password, generation)
            }

        override suspend fun logout() {
            authGeneration.incrementAndGet()
            local.clearAuth()
        }

        override suspend fun ensureSessionToken(): Result<String> =
            authMutex.withLock {
                val current = sessionHolder.session.token
                if (current.isNotBlank()) {
                    return@withLock Result.success(current)
                }
                reloginWithStoredCredentialsLocked()
            }

        override suspend fun refreshSessionToken(): Result<String> =
            authMutex.withLock {
                reloginWithStoredCredentialsLocked()
            }

        private suspend fun reloginWithStoredCredentialsLocked(): Result<String> {
            // 代次在读取凭据前捕获：读取后发生的登出或新登录都会使本次提交失效。
            val generation = authGeneration.incrementAndGet()
            val credentials =
                local.storedCredentials()
                    ?: return Result.failure(IllegalStateException(NOT_LOGGED_IN_MESSAGE))
            return OperationTrace.run(log, "xinghuo-token-refresh") {
                val result =
                    loginLocked(credentials.first, credentials.second, generation)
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

        private suspend fun loginLocked(
            account: String,
            password: String,
            generation: Long,
        ): Result<Unit> =
            remote
                .login(account, password)
                .mapCatching { envelope ->
                    envelope.requireOk()
                    val token = envelope.decodeToken()
                    if (token.isBlank()) {
                        throw IllegalStateException(LOGIN_NO_TOKEN_MESSAGE)
                    }
                    token
                }.fold(
                    onSuccess = { token ->
                        if (authGeneration.get() != generation) {
                            return@fold Result.failure(IllegalStateException(NOT_LOGGED_IN_MESSAGE))
                        }
                        try {
                            local.saveLogin(
                                XinghuoSession(token = token, account = account),
                                password,
                            )
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: IOException) {
                            return@fold Result.failure(error)
                        } catch (error: GeneralSecurityException) {
                            return@fold Result.failure(error)
                        }
                        if (authGeneration.get() != generation) {
                            // 落盘期间发生登出：清除本次迟到写入，避免旧会话复活。
                            try {
                                local.clearAuth()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: IOException) {
                                OperationTrace.failure(
                                    log,
                                    error,
                                    "xinghuo stale session clear failed",
                                )
                            } catch (error: GeneralSecurityException) {
                                OperationTrace.failure(
                                    log,
                                    error,
                                    "xinghuo stale session clear failed",
                                )
                            }
                            return@fold Result.failure(IllegalStateException(NOT_LOGGED_IN_MESSAGE))
                        }
                        Result.success(Unit)
                    },
                    onFailure = { Result.failure(it) },
                )

        private fun XinghuoEnvelope.decodeToken(): String =
            (data as? JsonObject)?.get(XinghuoApiConfig.FIELD_TOKEN)?.asStringOrNull().orEmpty()
    }

/** JSON 字符串取值；JSON null 视为缺失返回 null。 */
private fun kotlinx.serialization.json.JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private const val LOGIN_NO_TOKEN_MESSAGE = "登录失败，请重试"
private const val NOT_LOGGED_IN_MESSAGE = "星火助手未登录"
