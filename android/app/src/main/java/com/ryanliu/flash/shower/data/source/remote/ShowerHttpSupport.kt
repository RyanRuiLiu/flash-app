package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.core.logging.OperationTrace
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import org.slf4j.Logger

/** 挂起等待 OkHttp 响应；协程取消时同步取消请求。 */
internal suspend fun Call.awaitResponse(): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: java.io.IOException,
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

/** 解析 problem+json 的 `detail`；解析失败返回 null 并记录日志。 */
internal fun showerProblemDetail(
    raw: String,
    logger: Logger,
): String? =
    runCatching {
        Json
            .parseToJsonElement(raw)
            .jsonObject["detail"]
            ?.jsonPrimitive
            ?.contentOrNull
    }.onFailure { error ->
        OperationTrace.failure(logger, error, "浴室错误详情解析失败")
    }.getOrNull()
