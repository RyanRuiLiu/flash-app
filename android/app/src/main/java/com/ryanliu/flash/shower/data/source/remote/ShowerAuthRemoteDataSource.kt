package com.ryanliu.flash.shower.data.source.remote

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerAuthRemoteDataSource")

/** 令牌端点返回的访问/刷新令牌对。 */
data class ShowerAuthToken(
    val accessToken: String,
    val refreshToken: String,
)

/** 令牌端点 OAuth 错误响应（RFC 6749 §5.2）；`code` 为协议 error 字段。 */
class ShowerOAuthFailure(
    val code: String,
    message: String,
) : IllegalStateException(message)

/** ntu-shower `/api/v1/auth/me` 返回的账号标识与展示信息。 */
data class ShowerMe(
    val subject: String,
    val username: String,
    val name: String,
)

/**
 * Ryan Liu 账号中心与 ntu-shower 身份接口的远端数据源。
 *
 * 令牌交换与刷新按 RFC 6749 §4.1.3/§6 使用 `application/x-www-form-urlencoded` 提交到
 * `token_endpoint`；撤销按 RFC 7009 §2.1 以表单请求体提交。
 */
@Suppress("TooManyFunctions")
class ShowerAuthRemoteDataSource(
    private val client: OkHttpClient,
    private val authBaseUrl: HttpUrl,
    private val apiBaseUrl: HttpUrl,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /** Authorization Code + PKCE 兑换令牌。 */
    suspend fun exchangeAuthorizationCode(
        code: String,
        codeVerifier: String,
    ): Result<ShowerAuthToken> =
        execute {
            val raw =
                sendTokenRequest(
                    path = ShowerAuthConfig.PATH_TOKEN,
                    fields =
                        mapOf(
                            ShowerAuthConfig.PARAM_GRANT_TYPE to
                                ShowerAuthConfig.GRANT_TYPE_AUTHORIZATION_CODE,
                            ShowerAuthConfig.PARAM_CODE to code,
                            ShowerAuthConfig.PARAM_CODE_VERIFIER to codeVerifier,
                            ShowerAuthConfig.PARAM_REDIRECT_URI to ShowerAuthConfig.REDIRECT_URI,
                            ShowerAuthConfig.PARAM_CLIENT_ID to ShowerAuthConfig.CLIENT_ID,
                            ShowerAuthConfig.PARAM_RESOURCE to ShowerAuthConfig.RESOURCE,
                        ),
                )
            parseToken(raw)
        }

    /** 使用刷新令牌换取轮换后的新令牌对。 */
    suspend fun refreshToken(refreshToken: String): Result<ShowerAuthToken> =
        execute {
            val raw =
                sendTokenRequest(
                    path = ShowerAuthConfig.PATH_TOKEN,
                    fields =
                        mapOf(
                            ShowerAuthConfig.PARAM_GRANT_TYPE to
                                ShowerAuthConfig.GRANT_TYPE_REFRESH_TOKEN,
                            ShowerAuthConfig.PARAM_REFRESH_TOKEN to refreshToken,
                            ShowerAuthConfig.PARAM_CLIENT_ID to ShowerAuthConfig.CLIENT_ID,
                            ShowerAuthConfig.PARAM_RESOURCE to ShowerAuthConfig.RESOURCE,
                        ),
                    classifyOAuthError = true,
                )
            parseToken(raw)
        }

    /** 读取当前令牌对应的项目身份与展示名称。 */
    suspend fun fetchMe(accessToken: String): Result<ShowerMe> =
        execute {
            val url =
                checkNotNull(apiBaseUrl.resolve(ShowerAuthConfig.PATH_ME)) {
                    "无法解析账号信息地址: ${ShowerAuthConfig.PATH_ME}"
                }
            val request =
                Request
                    .Builder()
                    .url(url)
                    .header(
                        ShowerApiConfig.HEADER_AUTHORIZATION,
                        ShowerApiConfig.AUTH_BEARER_PREFIX + accessToken,
                    ).get()
                    .build()
            val response = client.newCall(request).awaitResponse()
            val raw =
                response.use { bodyResponse ->
                    val body = bodyResponse.body.string()
                    if (!bodyResponse.isSuccessful) {
                        error(
                            showerProblemDetail(body, log)
                                ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE,
                        )
                    }
                    body
                }
            val dto = ShowerJson.decodeFromString<ShowerMeResponseDto>(raw)
            if (dto.subject.isBlank()) {
                error("账号信息缺少 subject")
            }
            if (dto.username.isBlank()) {
                error("账号信息缺少 username")
            }
            ShowerMe(
                subject = dto.subject,
                username = dto.username,
                name = dto.name.ifBlank { dto.username },
            )
        }

    /** 撤销刷新令牌（RFC 7009）；本地登出不依赖该请求成功。 */
    suspend fun revokeRefreshToken(refreshToken: String): Result<Unit> =
        execute {
            val url =
                checkNotNull(authBaseUrl.resolve(ShowerAuthConfig.PATH_REVOKE)) {
                    "无法解析令牌撤销地址: ${ShowerAuthConfig.PATH_REVOKE}"
                }
            val body =
                formBody(
                    mapOf(
                        ShowerAuthConfig.PARAM_TOKEN to refreshToken,
                        ShowerAuthConfig.PARAM_TOKEN_TYPE_HINT to
                            ShowerAuthConfig.TOKEN_TYPE_HINT_REFRESH_TOKEN,
                        ShowerAuthConfig.PARAM_CLIENT_ID to ShowerAuthConfig.CLIENT_ID,
                    ),
                )
            val request =
                Request
                    .Builder()
                    .url(url)
                    .post(body)
                    .header(ShowerApiConfig.HEADER_ACCEPT, ShowerApiConfig.CONTENT_TYPE_JSON)
                    .build()
            val response = client.newCall(request).awaitResponse()
            response.use { bodyResponse ->
                val bodyText = bodyResponse.body.string()
                if (!bodyResponse.isSuccessful) {
                    error(
                        oauthError(bodyText) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE,
                    )
                }
            }
        }

    private suspend fun sendTokenRequest(
        path: String,
        fields: Map<String, String>,
        classifyOAuthError: Boolean = false,
    ): String {
        val url =
            checkNotNull(authBaseUrl.resolve(path)) {
                "无法解析令牌端点地址: $path"
            }
        val request =
            Request
                .Builder()
                .url(url)
                .post(formBody(fields))
                .header(ShowerApiConfig.HEADER_ACCEPT, ShowerApiConfig.CONTENT_TYPE_JSON)
                .build()
        val response = client.newCall(request).awaitResponse()
        return response.use { bodyResponse ->
            val raw = bodyResponse.body.string()
            if (!bodyResponse.isSuccessful) {
                if (classifyOAuthError) {
                    oauthFailure(raw)?.let { failure -> throw failure }
                }
                error(oauthError(raw) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE)
            }
            raw
        }
    }

    private fun formBody(fields: Map<String, String>): FormBody =
        FormBody
            .Builder()
            .apply {
                fields.forEach { (key, value) -> add(key, value) }
            }.build()

    private fun parseToken(raw: String): ShowerAuthToken {
        val dto = ShowerJson.decodeFromString<ShowerTokenResponseDto>(raw)
        check(dto.accessToken.isNotBlank()) { "令牌响应缺少 access_token" }
        check(dto.refreshToken.isNotBlank()) { "令牌响应缺少 refresh_token" }
        check(dto.tokenType.equals(ShowerAuthConfig.TOKEN_TYPE_BEARER, ignoreCase = true)) {
            "令牌响应 token_type 非 Bearer: ${dto.tokenType}"
        }
        return ShowerAuthToken(accessToken = dto.accessToken, refreshToken = dto.refreshToken)
    }

    private fun oauthFailure(raw: String): ShowerOAuthFailure? =
        runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            val code =
                obj[ShowerAuthConfig.PARAM_ERROR]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
                    ?: return@runCatching null
            val description =
                obj[ShowerAuthConfig.PARAM_ERROR_DESCRIPTION]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
            ShowerOAuthFailure(code = code, message = description ?: code)
        }.getOrNull()

    private fun oauthError(raw: String): String? =
        runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            sequenceOf(
                ShowerAuthConfig.PARAM_ERROR_DESCRIPTION,
                ShowerAuthConfig.PARAM_ERROR,
            ).mapNotNull { key ->
                obj[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            }.firstOrNull()
        }.getOrNull()

    private suspend fun <T> execute(block: suspend () -> T): Result<T> =
        withContext(ioDispatcher) {
            try {
                Result.success(block())
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                Result.failure(error)
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (error: IllegalArgumentException) {
                Result.failure(error)
            }
        }
}

@Serializable
private data class ShowerTokenResponseDto(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("token_type") val tokenType: String = "",
)

@Serializable
private data class ShowerMeResponseDto(
    val subject: String = "",
    val username: String = "",
    val name: String = "",
)
