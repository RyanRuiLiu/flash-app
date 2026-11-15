package com.ryanliu.flash.xinghuo.remote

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

    /** 业务失败时抛出错误，message 为服务端文案；文案缺失时回落统一失败文案。 */
    fun requireOk() {
        if (!isOk) {
            throw IllegalStateException(msg.orEmpty().ifEmpty { FAILURE_MESSAGE })
        }
    }

    private companion object {
        const val CODE_OK = 0
        const val FAILURE_MESSAGE = "操作失败"
    }
}
