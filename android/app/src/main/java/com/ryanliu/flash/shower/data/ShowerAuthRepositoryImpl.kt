package com.ryanliu.flash.shower.data

import android.net.Uri
import androidx.core.net.toUri
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.source.local.ShowerAuthLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthConfig
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthRemoteDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerOAuthFailure
import com.ryanliu.flash.shower.data.source.remote.ShowerPkce
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerAuthRepositoryImpl")

/**
 * 浴室账号认证实现：授权码 + PKCE 登录、令牌轮换刷新与本地会话持久化。
 *
 * 授权请求由系统浏览器承载；等待回跳期间仅在进程内保留 state 与 code_verifier，
 * 进程被回收后回跳按登录请求失效处理，要求重新发起登录。
 */
@Singleton
@Suppress("TooManyFunctions")
class ShowerAuthRepositoryImpl
    @Inject
    constructor(
        private val localDataSource: ShowerAuthLocalDataSource,
        private val remoteDataSource: ShowerAuthRemoteDataSource,
        @ShowerCoroutineScope private val scope: CoroutineScope,
    ) : ShowerAuthRepository,
        ShowerTokenRefresher {
        override val session: StateFlow<ShowerAuthSession> = localDataSource.session

        private val mutableMessages =
            MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        override val messages: SharedFlow<String> = mutableMessages.asSharedFlow()

        private val pendingAuthorization = AtomicReference<PendingAuthorization?>(null)
        private val authFlowLock = Any()
        private val authorizationGeneration = AtomicLong(0)
        private val refreshLock = Any()
        private val sessionGeneration = AtomicLong(0)
        private val commitMutex = Mutex()

        override fun beginAuthorization(): Result<String> =
            runCatching {
                val codeVerifier = ShowerPkce.newCodeVerifier()
                val state = ShowerPkce.newState()
                val generation =
                    synchronized(authFlowLock) {
                        val next = authorizationGeneration.incrementAndGet()
                        pendingAuthorization.set(
                            PendingAuthorization(
                                state = state,
                                codeVerifier = codeVerifier,
                                authorizationGeneration = next,
                            ),
                        )
                        next
                    }
                check(generation > 0)
                buildAuthorizationUrl(state = state, codeVerifier = codeVerifier)
            }.onFailure { error ->
                OperationTrace.event(
                    logger = log,
                    action = "shower-auth-authorize",
                    category = "process",
                    outcome = "failure",
                    message = "shower authorization request build failed",
                    error,
                )
            }

        override fun handleAuthorizationRedirect(uri: String) {
            if (ShowerAuthConfig.matchesRedirectUri(uri)) {
                handleRedirectUri(uri.toUri())
            }
        }

        private fun handleRedirectUri(parsed: Uri) {
            val issuer = parsed.getQueryParameter(ShowerAuthConfig.PARAM_ISSUER)
            if (issuer != ShowerAuthConfig.ISSUER_ID) {
                invalidatePendingAuthorization()
                OperationTrace.event(
                    logger = log,
                    action = "shower-auth-callback",
                    category = "process",
                    outcome = "failure",
                    message = "shower authorization callback rejected: issuer mismatch",
                )
                emitMessage(LOGIN_FAILED_MESSAGE)
                return
            }
            val error = parsed.getQueryParameter(ShowerAuthConfig.PARAM_ERROR)
            when {
                !error.isNullOrBlank() -> {
                    invalidatePendingAuthorization()
                    OperationTrace.event(
                        logger = log,
                        action = "shower-auth-callback",
                        category = "process",
                        outcome = "failure",
                        message = "shower authorization denied error={}",
                        error,
                    )
                    emitMessage(LOGIN_FAILED_MESSAGE)
                }

                else -> {
                    val state = parsed.getQueryParameter(ShowerAuthConfig.PARAM_STATE).orEmpty()
                    val code = parsed.getQueryParameter(ShowerAuthConfig.PARAM_CODE).orEmpty()
                    val pending = pendingAuthorization.getAndSet(null)
                    if (pending == null || state != pending.state || code.isBlank()) {
                        authorizationGeneration.incrementAndGet()
                        OperationTrace.event(
                            logger = log,
                            action = "shower-auth-callback",
                            category = "process",
                            outcome = "failure",
                            message =
                                "shower authorization callback rejected: " +
                                    "missing or mismatched state",
                        )
                        emitMessage(LOGIN_EXPIRED_MESSAGE)
                    } else {
                        scope.launch {
                            completeAuthorization(code = code, pending = pending)
                        }
                    }
                }
            }
        }

        override suspend fun logout() {
            invalidatePendingAuthorization()
            val current = session.value
            sessionGeneration.incrementAndGet()
            commitMutex.withLock {
                localDataSource.clearSession()
            }
            if (current.refreshToken.isNotBlank()) {
                scope.launch {
                    remoteDataSource
                        .revokeRefreshToken(current.refreshToken)
                        .onSuccess {
                            OperationTrace.event(
                                logger = log,
                                action = "shower-auth-revoke",
                                category = "network",
                                outcome = "success",
                                message = "shower refresh token revoked",
                            )
                        }.onFailure { error ->
                            OperationTrace.event(
                                logger = log,
                                action = "shower-auth-revoke",
                                category = "network",
                                outcome = "failure",
                                message = "shower refresh token revoke failed",
                                error,
                            )
                        }
                }
            }
        }

        override fun refreshSession(failedAccessToken: String): ShowerAuthSession? =
            synchronized(refreshLock) {
                val current = session.value
                when {
                    !current.isLoggedIn -> null
                    current.accessToken != failedAccessToken -> current
                    else -> refreshAndCommit(current)
                }
            }

        private fun refreshAndCommit(current: ShowerAuthSession): ShowerAuthSession? {
            val generation = sessionGeneration.get()
            return runBlocking { remoteDataSource.refreshToken(current.refreshToken) }
                .fold(
                    onSuccess = { token ->
                        val updated =
                            current.copy(
                                accessToken = token.accessToken,
                                refreshToken = token.refreshToken,
                            )
                        if (commitRefreshedSession(generation, updated)) {
                            OperationTrace.event(
                                logger = log,
                                action = "shower-auth-refresh",
                                category = "network",
                                outcome = "success",
                                message = "shower access token refreshed",
                            )
                            updated
                        } else {
                            null
                        }
                    },
                    onFailure = { error ->
                        if (error is ShowerOAuthFailure && error.code == "invalid_grant") {
                            OperationTrace.event(
                                logger = log,
                                action = "shower-auth-refresh",
                                category = "network",
                                outcome = "failure",
                                message = "shower refresh token rejected: invalid_grant",
                            )
                            if (clearSessionIfGeneration(generation)) {
                                emitMessage(SESSION_EXPIRED_MESSAGE)
                            }
                        } else {
                            OperationTrace.event(
                                logger = log,
                                action = "shower-auth-refresh",
                                category = "network",
                                outcome = "failure",
                                message = "shower token refresh failed",
                                error,
                            )
                        }
                        null
                    },
                )
        }

        private fun commitRefreshedSession(
            generation: Long,
            updated: ShowerAuthSession,
        ): Boolean =
            try {
                runBlocking {
                    commitMutex.withLock {
                        if (sessionGeneration.get() != generation) {
                            false
                        } else {
                            localDataSource.saveSession(updated)
                            true
                        }
                    }
                }
            } catch (error: IOException) {
                OperationTrace.failure(
                    log,
                    error,
                    "shower refreshed session persist failed",
                )
                false
            }

        private suspend fun completeAuthorization(
            code: String,
            pending: PendingAuthorization,
        ) {
            OperationTrace.run(log, "shower-auth-login") {
                val token =
                    remoteDataSource
                        .exchangeAuthorizationCode(code, pending.codeVerifier)
                        .getOrElse { error ->
                            failure(error, "shower authorization code exchange failed")
                            if (isAuthorizationCurrent(pending.authorizationGeneration)) {
                                emitMessage(LOGIN_FAILED_MESSAGE)
                            }
                            return@run
                        }
                if (!isAuthorizationCurrent(pending.authorizationGeneration)) {
                    revokeTokenQuietly(token.refreshToken)
                    return@run
                }
                val me =
                    remoteDataSource
                        .fetchMe(token.accessToken)
                        .getOrElse { error ->
                            failure(error, "shower account profile fetch failed")
                            revokeTokenQuietly(token.refreshToken)
                            if (isAuthorizationCurrent(pending.authorizationGeneration)) {
                                emitMessage(LOGIN_FAILED_MESSAGE)
                            }
                            return@run
                        }
                if (!isAuthorizationCurrent(pending.authorizationGeneration)) {
                    revokeTokenQuietly(token.refreshToken)
                    return@run
                }
                val newSession =
                    ShowerAuthSession(
                        accessToken = token.accessToken,
                        refreshToken = token.refreshToken,
                        subject = me.subject,
                        username = me.username,
                        name = me.name,
                    )
                val committed = commitAuthorizedSession(newSession, pending)
                if (!committed) {
                    revokeTokenQuietly(token.refreshToken)
                    if (isAuthorizationCurrent(pending.authorizationGeneration)) {
                        emitMessage(LOGIN_FAILED_MESSAGE)
                    }
                    return@run
                }
                success("shower login completed user={}", newSession.username)
                emitMessage(LOGIN_SUCCESS_MESSAGE)
            }
        }

        private suspend fun commitAuthorizedSession(
            newSession: ShowerAuthSession,
            pending: PendingAuthorization,
        ): Boolean =
            try {
                commitMutex.withLock {
                    if (!isAuthorizationCurrent(pending.authorizationGeneration)) {
                        return@withLock false
                    }
                    localDataSource.saveSession(newSession)
                    sessionGeneration.incrementAndGet()
                    true
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                OperationTrace.failure(log, error, "shower auth session persist failed")
                false
            }

        private suspend fun revokeTokenQuietly(refreshToken: String) {
            remoteDataSource.revokeRefreshToken(refreshToken).onFailure { revokeError ->
                OperationTrace.event(
                    logger = log,
                    action = "shower-auth-revoke",
                    category = "network",
                    outcome = "failure",
                    message = "shower login rollback revoke failed",
                    revokeError,
                )
            }
        }

        private fun isAuthorizationCurrent(generation: Long): Boolean =
            authorizationGeneration.get() == generation

        private fun invalidatePendingAuthorization() {
            synchronized(authFlowLock) {
                pendingAuthorization.set(null)
                authorizationGeneration.incrementAndGet()
            }
        }

        private fun clearSessionIfGeneration(generation: Long): Boolean =
            try {
                runBlocking {
                    commitMutex.withLock {
                        if (sessionGeneration.get() != generation) {
                            false
                        } else {
                            localDataSource.clearSession()
                            true
                        }
                    }
                }
            } catch (error: IOException) {
                OperationTrace.failure(log, error, "shower auth session clear failed")
                false
            }

        private fun buildAuthorizationUrl(
            state: String,
            codeVerifier: String,
        ): String {
            val base =
                checkNotNull(
                    ShowerAuthConfig.ISSUER.toHttpUrl().resolve(ShowerAuthConfig.PATH_AUTHORIZE),
                ) {
                    "无法解析授权端点地址"
                }
            return base
                .newBuilder()
                .addQueryParameter(
                    ShowerAuthConfig.PARAM_RESPONSE_TYPE,
                    ShowerAuthConfig.RESPONSE_TYPE_CODE,
                ).addQueryParameter(ShowerAuthConfig.PARAM_CLIENT_ID, ShowerAuthConfig.CLIENT_ID)
                .addQueryParameter(
                    ShowerAuthConfig.PARAM_REDIRECT_URI,
                    ShowerAuthConfig.REDIRECT_URI,
                ).addQueryParameter(ShowerAuthConfig.PARAM_SCOPE, ShowerAuthConfig.SCOPE)
                .addQueryParameter(ShowerAuthConfig.PARAM_STATE, state)
                .addQueryParameter(
                    ShowerAuthConfig.PARAM_CODE_CHALLENGE,
                    ShowerPkce.challenge(codeVerifier),
                ).addQueryParameter(
                    ShowerAuthConfig.PARAM_CODE_CHALLENGE_METHOD,
                    ShowerAuthConfig.CODE_CHALLENGE_METHOD_S256,
                ).addQueryParameter(ShowerAuthConfig.PARAM_RESOURCE, ShowerAuthConfig.RESOURCE)
                .build()
                .toString()
        }

        private fun emitMessage(message: String) {
            mutableMessages.tryEmit(message)
        }

        private data class PendingAuthorization(
            val state: String,
            val codeVerifier: String,
            val authorizationGeneration: Long,
        )

        private companion object {
            const val MESSAGE_BUFFER = 8
            const val LOGIN_SUCCESS_MESSAGE = "登录成功"
            const val LOGIN_FAILED_MESSAGE = "登录失败，请重试"
            const val LOGIN_EXPIRED_MESSAGE = "登录请求已失效，请重新登录"
            const val SESSION_EXPIRED_MESSAGE = "登录已失效，请重新登录"
        }
    }
