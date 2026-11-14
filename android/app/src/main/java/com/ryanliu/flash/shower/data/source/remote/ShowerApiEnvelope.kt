package com.ryanliu.flash.shower.data.source.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * ntu-shower 的命令结果。
 *
 * `status` 为闭集（`ok` / `failed` / `timeout` / `rejected`）；分支判定必须依据
 * [status] 与 [reasonCode]，不得解析 [terminalMessage] 的文案。
 */
@Serializable
data class ShowerApiEnvelope(
    val status: String,
    @SerialName("reason_code")
    val reasonCode: String = "",
    @SerialName("terminal_message")
    val terminalMessage: String = "",
) {
    /** 是否做成了。 */
    val isOk: Boolean
        get() = status == ShowerApiConfig.STATUS_OK

    /** Snackbar 文案：terminalMessage 归一为单行；为空回落到 fallback。 */
    fun snackbarText(fallback: String): String =
        normalize(terminalMessage).ifEmpty { normalize(fallback) }

    private fun normalize(value: String): String =
        value
            .trim()
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(Regex("\\s+"), " ")

    companion object {
        private val json =
            Json {
                ignoreUnknownKeys = true
                isLenient = true
            }

        fun parse(raw: String): ShowerApiEnvelope = json.decodeFromString(raw)
    }
}
