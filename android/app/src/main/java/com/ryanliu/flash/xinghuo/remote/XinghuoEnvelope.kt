package com.ryanliu.flash.xinghuo.remote

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 星火助手响应信封；`code == 0` 为业务成功。
 *
 * 服务端另以 `code == 401`（或 HTTP 401）表示登录失效，语义处理在会话层。
 */
@Serializable
data class XinghuoEnvelope(
    val code: Int,
    val msg: String? = null,
    val data: JsonElement? = null,
) {
    /** 是否做成了。 */
    val isOk: Boolean
        get() = code == CODE_OK

    /** 登录失效。 */
    val isUnauthorized: Boolean
        get() = code == CODE_UNAUTHORIZED

    /** 业务失败时抛出错误，message 为服务端文案；文案缺失时回落统一失败文案。 */
    fun requireOk() {
        if (!isOk) {
            throw IllegalStateException(msg.orEmpty().ifEmpty { FAILURE_MESSAGE })
        }
    }

    /** 解码 `data`；缺载荷视为业务失败。 */
    fun <T> requireData(deserializer: DeserializationStrategy<T>): T =
        data?.let { element -> XinghuoJson.decodeFromJsonElement(deserializer, element) }
            ?: throw IllegalStateException(FAILURE_MESSAGE)
}

private const val CODE_OK = 0
private const val CODE_UNAUTHORIZED = 401
private const val FAILURE_MESSAGE = "操作失败"
