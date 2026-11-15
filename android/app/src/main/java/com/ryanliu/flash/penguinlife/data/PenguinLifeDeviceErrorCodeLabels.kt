package com.ryanliu.flash.penguinlife.data

/**
 * 将 `goods/normal/details` 的 `deviceErrorCode` 精简为主页 metric 短文案。
 *
 * 未知码返回「异常」。
 */
internal fun penguinLifeDeviceStatusLabel(deviceErrorCode: String?): String {
    val normalized = deviceErrorCode?.trim().orEmpty()
    if (normalized.isEmpty() || normalized == "0") {
        return LABEL_IDLE
    }
    return when (normalized) {
        "2", "4109" -> LABEL_IN_USE
        "7" -> LABEL_RESERVED
        "-100" -> LABEL_TIMEOUT
        "4000" -> LABEL_UNBOUND
        "4111", "4112" -> LABEL_DISABLED
        "4204" -> LABEL_OFFLINE
        "4103", "4107", "4110", "4201", "4202" -> LABEL_FAULT
        else -> LABEL_ABNORMAL
    }
}

internal const val LABEL_IDLE = "空闲"
internal const val LABEL_IN_USE = "使用中"
internal const val LABEL_RESERVED = "已预约"
internal const val LABEL_TIMEOUT = "超时"
internal const val LABEL_UNBOUND = "未绑定"
internal const val LABEL_DISABLED = "已停用"
internal const val LABEL_OFFLINE = "离线"
internal const val LABEL_FAULT = "故障"
internal const val LABEL_ABNORMAL = "异常"
