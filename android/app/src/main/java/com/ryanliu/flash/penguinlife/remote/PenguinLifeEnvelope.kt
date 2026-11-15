package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** 胖乖生活网关响应信封；仅 `code == 0` 表示业务成功。 */
@Serializable
data class PenguinLifeApiEnvelope(
    val code: Int,
    val msg: String? = null,
    val data: JsonElement? = null,
    val t: Long? = null,
) {
    val isSuccess: Boolean
        get() = code == 0

    /** 业务失败时抛出对应 [PenguinLifeError]。 */
    fun requireSuccess() {
        if (!isSuccess) {
            throw toPenguinLifeError()
        }
    }

    /** 解码 `data`；缺载荷视为业务错误。 */
    fun <T> requireData(deserializer: DeserializationStrategy<T>): T =
        decodeData(deserializer)
            ?: throw PenguinLifeError.Business(code, msg.orEmpty())

    /** 从成功信封解析布尔 `data`（JSON true/false 或 "true"/"false" 字符串）。 */
    fun decodeBooleanData(): Boolean? =
        when (val payload = data) {
            is JsonPrimitive -> {
                payload.booleanOrNull
                    ?: payload.content.toBooleanStrictOrNull()
            }

            else -> {
                null
            }
        }

    private fun <T> decodeData(deserializer: DeserializationStrategy<T>): T? =
        data?.let { element ->
            kotlinx.serialization.json.Json
                .decodeFromJsonElement(deserializer, element)
        }
}

/** 胖乖生活错误分类：传输失败与业务失败统一收口。业务类错误的 message 即服务端 msg 原文。 */
internal sealed class PenguinLifeError : Exception() {
    /** token 无效或已失效（信封 `code = 2`）。 */
    class NotLoggedIn(
        override val message: String,
    ) : PenguinLifeError()

    /** 短信验证码错误（信封 `code = 1001`）。 */
    class InvalidSmsCode(
        override val message: String,
    ) : PenguinLifeError()

    /** 其余业务错误；`code = 200` 等非 0 成功码也归此类。 */
    class Business(
        val code: Int,
        override val message: String,
    ) : PenguinLifeError()

    /** HTTP 传输失败或响应不可解析。 */
    class NetworkError(
        cause: Throwable,
    ) : PenguinLifeError()
}

internal fun Throwable.toPenguinLifeError(): PenguinLifeError =
    when (this) {
        is PenguinLifeError -> this
        else -> PenguinLifeError.NetworkError(this)
    }

/** 信封业务码到错误类型的映射（msg 原文随错误携带）。 */
internal fun PenguinLifeApiEnvelope.toPenguinLifeError(): PenguinLifeError =
    when (code) {
        CODE_NOT_LOGGED_IN -> PenguinLifeError.NotLoggedIn(msg.orEmpty())
        CODE_INVALID_SMS -> PenguinLifeError.InvalidSmsCode(msg.orEmpty())
        else -> PenguinLifeError.Business(code, msg.orEmpty())
    }

private const val CODE_INVALID_SMS = 1001
private const val CODE_NOT_LOGGED_IN = 2

/** 业务族错误（服务端已给出原因）的服务端 msg 原文；传输/解析类返回 null。 */
fun Throwable.penguinLifeBusinessMessageOrNull(): String? =
    when (val error = toPenguinLifeError()) {
        is PenguinLifeError.NotLoggedIn -> error.message
        is PenguinLifeError.InvalidSmsCode -> error.message
        is PenguinLifeError.Business -> error.message
        is PenguinLifeError.NetworkError -> null
    }

/** 统一的用户可读文案：业务错误透传服务端 msg 原文；传输失败为「网络异常，请稍后重试」。 */
fun Throwable.penguinLifeUserMessage(): String = penguinLifeBusinessMessageOrNull() ?: "网络异常，请稍后重试"
