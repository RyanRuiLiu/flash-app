package com.ryanliu.flash.penguinlife.session

import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiEnvelope
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import java.io.IOException
import java.security.GeneralSecurityException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import timber.log.Timber

/** 会话探测结果。 */
enum class PenguinLifeSessionProbeResult {
    /** 未登录，未发起探测。 */
    IDLE,

    /** 会话有效，或网络失败静默保留本地会话。 */
    VALID,

    /** token 已失效，本地会话已清。 */
    INVALID,
}

/**
 * 会话业务规则：登录（短信验证码）、探测、登出、token 导入。
 */
class PenguinLifeSessionRepository(
    private val remote: PenguinLifeRemoteDataSource,
    private val sessionHolder: PenguinLifeSessionHolder,
    private val localStore: PenguinLifeLocalSessionStore,
) {
    /**
     * 发送登录验证码。
     */
    suspend fun sendLoginCode(phone: String): Result<Unit> =
        remote
            .sendCode(
                fields =
                    mapOf(
                        PenguinLifeApiConfig.FIELD_PHONE to phone,
                        PenguinLifeApiConfig.FIELD_TEMPLATE to PenguinLifeApiConfig.TEMPLATE_REG,
                    ),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
            }

    /**
     * 短信验证码登录；成功后持久化会话。
     */
    suspend fun login(
        phone: String,
        verify: String,
    ): Result<Unit> =
        remote
            .userReg(
                fields =
                    mapOf(
                        PenguinLifeApiConfig.FIELD_CHANNEL to PenguinLifeApiConfig.CHANNEL,
                        PenguinLifeApiConfig.FIELD_PHONE to phone,
                        PenguinLifeApiConfig.FIELD_VERIFY to verify,
                    ),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                val token = decodeToken(envelope)
                if (token.isBlank()) {
                    // code=0 但服务端未发放 token（如 forcedBind 场景）。
                    throw PenguinLifeError.Business(envelope.code, "登录失败，服务端未返回 Token")
                }
                token
            }.fold(
                // 持久化是挂起点，移出 mapCatching：其捕获会吞掉取消异常。
                onSuccess = { token -> persistSession(token = token, phone = phone) },
                onFailure = { Result.failure(it) },
            )

    /** 持久化登录会话；取消异常向上传播，落盘与加解密失败按登录失败处理。 */
    private suspend fun persistSession(
        token: String,
        phone: String,
    ): Result<Unit> =
        try {
            localStore.saveSession(PenguinLifeSession(token = token, phone = phone))
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: GeneralSecurityException) {
            Result.failure(error)
        }

    /**
     * 会话探测：未登录返回 [PenguinLifeSessionProbeResult.IDLE]；
     * token 失效清本地会话返回 [PenguinLifeSessionProbeResult.INVALID]；
     * 网络等失败静默保留本地会话返回 [PenguinLifeSessionProbeResult.VALID]。
     */
    suspend fun probeSession(): PenguinLifeSessionProbeResult {
        if (!sessionHolder.session.isLoggedIn) {
            return PenguinLifeSessionProbeResult.IDLE
        }
        val tokenAtStart = sessionHolder.session.token
        return remote
            .userInfo(fields = emptyMap())
            .fold(
                onSuccess = { envelope ->
                    runCatching { envelope.requireSuccess() }
                        .fold(
                            onSuccess = { PenguinLifeSessionProbeResult.VALID },
                            onFailure = { error ->
                                handleProbeError(error, tokenAtStart)
                            },
                        )
                },
                onFailure = { error ->
                    handleProbeError(error, tokenAtStart)
                },
            )
    }

    /**
     * 仅清除本地登录信息；服务端 token 不注销，仍可经 Token 导入复用。
     */
    suspend fun clearLocalSession() {
        localStore.clearSession()
    }

    /**
     * 退出登录：有 token 时先请求服务端注销，随后清本地会话。
     */
    suspend fun logout(): Result<Unit> {
        val token = sessionHolder.session.token
        if (token.isBlank()) {
            clearSessionQuietly()
            return Result.success(Unit)
        }
        val releaseResult =
            remote.userRelease(
                fields =
                    mapOf(
                        PenguinLifeApiConfig.FIELD_CHANNEL to PenguinLifeApiConfig.CHANNEL_RELEASE,
                    ),
            )
        clearSessionQuietly()
        return releaseResult.mapCatching { it.requireSuccess() }
    }

    /** 清本地会话；落盘失败不阻塞登出，内存会话仍清空（不再以旧 token 发请求）。 */
    private suspend fun clearSessionQuietly() {
        try {
            localStore.clearSession()
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Timber.w(error, "退出登录清理本地会话落盘失败，仅清内存会话")
            sessionHolder.set(PenguinLifeSession())
        } catch (error: GeneralSecurityException) {
            Timber.w(error, "退出登录清理本地会话落盘失败，仅清内存会话")
            sessionHolder.set(PenguinLifeSession())
        }
    }

    /**
     * 导入既有 token：经 user/info 校验后保存；校验响应携带的手机号一并入库。
     */
    suspend fun importSession(token: String): Result<Unit> =
        remote
            .userInfo(
                fields = mapOf(PenguinLifeApiConfig.FIELD_TOKEN to token),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                decodePhone(envelope)
            }.fold(
                // 持久化是挂起点，移出 mapCatching：其捕获会吞掉取消异常。
                onSuccess = { phone -> persistSession(token = token, phone = phone) },
                onFailure = { Result.failure(it) },
            )

    private fun decodePhone(envelope: PenguinLifeApiEnvelope): String =
        (envelope.data as? JsonObject)?.get("phone").asStringOrNull() ?: ""

    private suspend fun handleProbeError(
        error: Throwable,
        tokenAtStart: String,
    ): PenguinLifeSessionProbeResult =
        if (error is PenguinLifeError.NotLoggedIn && sessionHolder.session.token == tokenAtStart) {
            localStore.clearSession()
            PenguinLifeSessionProbeResult.INVALID
        } else {
            Timber.w(error, "会话探测失败，保留本地会话")
            PenguinLifeSessionProbeResult.VALID
        }

    private fun decodeToken(envelope: PenguinLifeApiEnvelope): String =
        (envelope.data as? JsonObject)?.get("token").asStringOrNull() ?: ""
}

/** JSON 字符串取值；JSON null 视为缺失返回 null。 */
private fun kotlinx.serialization.json.JsonElement?.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
