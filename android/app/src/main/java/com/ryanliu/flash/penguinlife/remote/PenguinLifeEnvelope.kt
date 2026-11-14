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
            ?: throw PenguinLifeError.Business(code, msg)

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

/** 胖乖生活错误分类：传输失败与业务失败统一收口。 */
internal sealed class PenguinLifeError : Exception() {
    /** token 无效或已失效（信封 `code = 2`）。 */
    class NotLoggedIn : PenguinLifeError()

    /** 短信验证码错误（信封 `code = 1001`）。 */
    class InvalidSmsCode : PenguinLifeError()

    /** 其余业务错误；`code = 200` 等非 0 成功码也归此类。 */
    class Business(
        val code: Int,
        message: String?,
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

/** 信封业务码到错误类型的映射。 */
internal fun PenguinLifeApiEnvelope.toPenguinLifeError(): PenguinLifeError =
    when (code) {
        CODE_NOT_LOGGED_IN -> PenguinLifeError.NotLoggedIn()
        CODE_INVALID_SMS -> PenguinLifeError.InvalidSmsCode()
        else -> PenguinLifeError.Business(code, msg)
    }

private const val CODE_INVALID_SMS = 1001
private const val CODE_NOT_LOGGED_IN = 2

/** 统一的用户可读错误文案。 */
fun Throwable.penguinLifeUserMessage(): String =
    when (val error = toPenguinLifeError()) {
        is PenguinLifeError.NotLoggedIn -> "登录已失效，请重新登录"
        is PenguinLifeError.InvalidSmsCode -> "验证码错误"
        is PenguinLifeError.Business -> error.message ?: "操作失败"
        is PenguinLifeError.NetworkError -> "网络异常"
    }
