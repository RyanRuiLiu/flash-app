package com.ryanliu.flash.shower.data.source.remote

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerAuthRemoteDataSource")

/** 令牌端点返回的访问/刷新令牌对。 */
data class ShowerAuthToken(
    val accessToken: String,
    val refreshToken: String,
)

/** ntu-shower `/api/v1/auth/me` 返回的账号标识与展示信息。 */
data class ShowerMe(
    val subject: String,
    val username: String,
    val name: String,
)

/**
 * Ryan Liu 账号中心与 ntu-shower 身份接口的远端数据源。
 *
 * 令牌端点与刷新端点按账号中心（Casdoor）官方接口接收 JSON 请求体，字段名沿用
 * RFC 6749、RFC 7636 与 RFC 8707；撤销端点按 RFC 7009 参数放在查询串中。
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
                    path = ShowerAuthConfig.PATH_REFRESH,
                    fields =
                        mapOf(
                            ShowerAuthConfig.PARAM_GRANT_TYPE to
                                ShowerAuthConfig.GRANT_TYPE_REFRESH_TOKEN,
                            ShowerAuthConfig.PARAM_REFRESH_TOKEN to refreshToken,
                            ShowerAuthConfig.PARAM_CLIENT_ID to ShowerAuthConfig.CLIENT_ID,
                            ShowerAuthConfig.PARAM_RESOURCE to ShowerAuthConfig.RESOURCE,
                        ),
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
            val baseUrl =
                checkNotNull(authBaseUrl.resolve(ShowerAuthConfig.PATH_REVOKE)) {
                    "无法解析令牌撤销地址: ${ShowerAuthConfig.PATH_REVOKE}"
                }
            val url =
                baseUrl
                    .newBuilder()
                    .addQueryParameter(ShowerAuthConfig.PARAM_TOKEN, refreshToken)
                    .addQueryParameter(
                        ShowerAuthConfig.PARAM_TOKEN_TYPE_HINT,
                        ShowerAuthConfig.TOKEN_TYPE_HINT_REFRESH_TOKEN,
                    ).addQueryParameter(
                        ShowerAuthConfig.PARAM_CLIENT_ID,
                        ShowerAuthConfig.CLIENT_ID,
                    ).build()
            val request =
                Request
                    .Builder()
                    .url(url)
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
            val response = client.newCall(request).awaitResponse()
            response.use { bodyResponse ->
                val body = bodyResponse.body.string()
                if (!bodyResponse.isSuccessful) {
                    error(
                        oauthError(body) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE,
                    )
                }
            }
        }

    private suspend fun sendTokenRequest(
        path: String,
        fields: Map<String, String>,
    ): String {
        val url =
            checkNotNull(authBaseUrl.resolve(path)) {
                "无法解析令牌端点地址: $path"
            }
        val payload =
            buildJsonObject {
                fields.forEach { (key, value) ->
                    put(key, JsonPrimitive(value))
                }
            }
        val body = payload.toString().toRequestBody(ShowerApiConfig.CONTENT_TYPE_JSON.toMediaType())
        val request =
            Request
                .Builder()
                .url(url)
                .post(body)
                .header(ShowerApiConfig.HEADER_CONTENT_TYPE, ShowerApiConfig.CONTENT_TYPE_JSON)
                .build()
        val response = client.newCall(request).awaitResponse()
        return response.use { bodyResponse ->
            val raw = bodyResponse.body.string()
            if (!bodyResponse.isSuccessful) {
                error(oauthError(raw) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE)
            }
            raw
        }
    }

    private fun parseToken(raw: String): ShowerAuthToken {
        val dto = ShowerJson.decodeFromString<ShowerTokenResponseDto>(raw)
        check(dto.accessToken.isNotBlank()) { "令牌响应缺少 access_token" }
        check(dto.refreshToken.isNotBlank()) { "令牌响应缺少 refresh_token" }
        check(dto.tokenType.equals(ShowerAuthConfig.TOKEN_TYPE_BEARER, ignoreCase = true)) {
            "令牌响应 token_type 非 Bearer: ${dto.tokenType}"
        }
        return ShowerAuthToken(accessToken = dto.accessToken, refreshToken = dto.refreshToken)
    }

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
