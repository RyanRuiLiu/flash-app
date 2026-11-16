package com.ryanliu.flash.penguinlife.scan

import androidx.core.net.toUri

/**
 * 胖乖设备二维码 payload 解析。
 *
 * - 主域名须为 `qiekj.com`（任意子域）；不校验 path。
 * - 参数优先级：NQT → IMEI → SN。
 */
internal object PenguinLifeScanQrParser {
    private const val ROOT_HOST = "qiekj.com"

    /** 解析扫码原始串；域名不符或无 NQT/IMEI/SN 时返回 null。 */
    fun parse(rawValue: String): PenguinLifeScanQrPayload? {
        val uri = rawValue.trim().toUri()
        return if (isQiekjHost(uri.host)) {
            val type =
                PenguinLifeScanIdType.entries.firstOrNull { idType ->
                    !uri.getQueryParameter(idType.queryKey).isNullOrBlank()
                }
            val value = type?.let { uri.getQueryParameter(it.queryKey)?.trim() }.orEmpty()
            if (type != null && value.isNotEmpty()) {
                PenguinLifeScanQrPayload(idType = type, value = value)
            } else {
                null
            }
        } else {
            null
        }
    }

    private fun isQiekjHost(host: String?): Boolean {
        if (host.isNullOrBlank()) {
            return false
        }
        val normalized = host.trim().lowercase()
        return normalized == ROOT_HOST || normalized.endsWith(".$ROOT_HOST")
    }
}

/** 扫码识别到的设备标识类型（对应 query 键，亦为 scan/v2 请求键）。 */
internal enum class PenguinLifeScanIdType(
    val queryKey: String,
) {
    NQT("NQT"),
    IMEI("IMEI"),
    SN("SN"),
}

/** 解析成功的二维码载荷。 */
internal data class PenguinLifeScanQrPayload(
    val idType: PenguinLifeScanIdType,
    val value: String,
)
