package com.ryanliu.flash.shower.data.source.remote

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * 浴室状态远端数据源。
 *
 * GET 返回原始响应体由调用方解析；POST 返回解析后的命令结果。传输与 HTTP 失败均返回
 * [Result.failure]，失败消息优先取 problem+json 的 `detail`。
 *
 * @param client 已挂载身份拦截器的客户端。
 * @param baseUrl 须以 `/` 结尾。
 * @param ioDispatcher IO 调度器。
 */
@Suppress("TooManyFunctions")
class ShowerRemoteDataSource(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /** 发送 GET 并返回原始响应体；传输与 HTTP 失败返回 failure。 */
    suspend fun getJson(path: String): Result<String> =
        withContext(ioDispatcher) {
            try {
                Result.success(executeGet(path))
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

    /**
     * GET 并区分 404：2xx → 响应体，404 → Success(null)（资源缺失语义，如未 hold），
     * 其余非 2xx → failure（problem detail）。鉴权走延长服务密钥（ShowerHoldAuthTag）。
     */
    suspend fun getJsonOrNotFound(path: String): Result<String?> =
        withContext(ioDispatcher) {
            try {
                val response = client.newCall(buildGetRequest(path, holdAuth = true)).await()
                response.use { bodyResponse ->
                    val raw = bodyResponse.body.string()
                    when {
                        bodyResponse.code == HTTP_NOT_FOUND -> {
                            Result.success(null)
                        }

                        !bodyResponse.isSuccessful -> {
                            error(problemDetail(raw) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE)
                        }

                        else -> {
                            Result.success(raw)
                        }
                    }
                }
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

    private fun buildGetRequest(
        path: String,
        holdAuth: Boolean = false,
    ): Request {
        require(!path.startsWith("/")) { "path 不得带前导斜杠: $path" }
        val url = checkNotNull(baseUrl.resolve(path)) { "无法解析 path: $path" }
        val builder = Request.Builder().url(url).get()
        if (holdAuth) {
            builder.tag(ShowerHoldAuthTag::class.java, ShowerHoldAuthTag)
        }
        return builder.build()
    }

    private suspend fun executeGet(path: String): String {
        val response = client.newCall(buildGetRequest(path)).await()
        return response.use { bodyResponse ->
            val raw = bodyResponse.body.string()
            if (!bodyResponse.isSuccessful) {
                // 无 problem detail 的非 2xx 属传输族：统一网络文案（业务原文仅认 detail）。
                error(problemDetail(raw) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE)
            }
            raw
        }
    }

    /** 发送 JSON POST 并返回解析后的命令结果。 */
    suspend fun postJson(
        path: String,
        jsonBody: Map<String, Any?>,
    ): Result<ShowerApiEnvelope> =
        withContext(ioDispatcher) {
            try {
                Result.success(executePost(path, jsonBody))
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

    /** POST 并返回原始响应体（延长服务等非命令信封端点）。鉴权走延长服务密钥。 */
    suspend fun postJsonRaw(
        path: String,
        jsonBody: Map<String, Any?>,
    ): Result<String> =
        withContext(ioDispatcher) {
            try {
                Result.success(executePostRaw(path, jsonBody))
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

    private suspend fun executePostRaw(
        path: String,
        jsonBody: Map<String, Any?>,
    ): String {
        require(!path.startsWith("/")) { "path 不得带前导斜杠: $path" }
        val url = checkNotNull(baseUrl.resolve(path)) { "无法解析 path: $path" }
        val payload =
            buildMap<String, Any?> {
                jsonBody.forEach { (key, value) ->
                    when (value) {
                        null -> put(key, null)
                        is Int -> put(key, value.toDouble())
                        is Number -> put(key, value.toDouble())
                        else -> put(key, value.toString())
                    }
                }
            }
        val body =
            Json
                .encodeToString(
                    kotlinx.serialization.json.JsonObject
                        .serializer(),
                    kotlinx.serialization.json.JsonObject(
                        payload.mapValues { (_, value) ->
                            when (value) {
                                null -> kotlinx.serialization.json.JsonNull
                                is Double -> kotlinx.serialization.json.JsonPrimitive(value)
                                else -> kotlinx.serialization.json.JsonPrimitive(value.toString())
                            }
                        },
                    ),
                ).toRequestBody(ShowerApiConfig.CONTENT_TYPE_JSON.toMediaType())
        val request =
            Request
                .Builder()
                .url(url)
                .post(body)
                .tag(ShowerHoldAuthTag::class.java, ShowerHoldAuthTag)
                .header(ShowerApiConfig.HEADER_CONTENT_TYPE, ShowerApiConfig.CONTENT_TYPE_JSON)
                .build()
        val response = client.newCall(request).await()
        return response.use { bodyResponse ->
            val raw = bodyResponse.body.string()
            if (!bodyResponse.isSuccessful) {
                error(problemDetail(raw) ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE)
            }
            raw
        }
    }

    private suspend fun executePost(
        path: String,
        jsonBody: Map<String, Any?>,
    ): ShowerApiEnvelope = ShowerApiEnvelope.parse(executePostRaw(path, jsonBody))

    /** 水控板：授权出水。 */
    suspend fun waterOpen(doorNo: Int): Result<ShowerApiEnvelope> =
        postJson(
            path = ShowerApiConfig.PATH_WATER_OPEN,
            jsonBody = mapOf(ShowerApiConfig.FIELD_DOOR_NO to doorNo),
        )

    /** 水控板：断水。 */
    suspend fun waterClose(doorNo: Int): Result<ShowerApiEnvelope> =
        postJson(
            path = ShowerApiConfig.PATH_WATER_CLOSE,
            jsonBody = mapOf(ShowerApiConfig.FIELD_DOOR_NO to doorNo),
        )

    /** 水控板：读板配置与状态（原始 `data.boards[]` 由调用方解析）。 */
    suspend fun waterStatus(): Result<String> = getJson(ShowerApiConfig.PATH_WATER_STATUS)

    private fun problemDetail(raw: String): String? =
        runCatching {
            Json
                .parseToJsonElement(raw)
                .jsonObject["detail"]
                ?.jsonPrimitive
                ?.contentOrNull
        }.getOrNull()

    private suspend fun Call.await(): Response =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { cancel() }
            enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                    }

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        if (continuation.isActive) {
                            continuation.resume(response)
                        } else {
                            response.close()
                        }
                    }
                },
            )
        }
}

private const val HTTP_NOT_FOUND = 404
