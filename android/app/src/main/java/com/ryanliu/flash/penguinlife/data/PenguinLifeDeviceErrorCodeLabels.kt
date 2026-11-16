package com.ryanliu.flash.penguinlife.data

/** 设备短标签常量（主页 metric 行与详情页设备区共用）。 */
internal const val LABEL_IDLE = "空闲"
internal const val LABEL_IN_USE = "使用中"
internal const val LABEL_RESERVED = "已预约"
internal const val LABEL_TIMEOUT = "超时"
internal const val LABEL_UNBOUND = "未绑定"
internal const val LABEL_DISABLED = "已停用"
internal const val LABEL_OFFLINE = "离线"
internal const val LABEL_FAULT = "故障"
internal const val LABEL_ABNORMAL = "异常"

/** 主页加载失败短文案（余额/喝水卡占位与洗衣机卡失败列共用）。 */
internal const val LABEL_LOAD_FAILURE = "加载失败"

/**
 * 设备错误码语义分类唯一码表：主页短标签与开阀拦截长文案都从分类派生，
 * 强制两处口径一致（历史上两表各自维护且已分歧）。
 */
internal enum class PenguinLifeDeviceErrorCodeClass(
    val label: String,
    val userMessage: String,
) {
    /** 空码 / `0`；可开阀，不产生拦截文案。 */
    IDLE(LABEL_IDLE, ""),

    /** 软占用：可能他人在用，也可能自己未结束的会话（由 water/sync 区分）。 */
    IN_USE(LABEL_IN_USE, "设备工作中，请更换设备使用"),
    RESERVED(LABEL_RESERVED, "设备被预约，请更换设备使用"),
    TIMEOUT(LABEL_TIMEOUT, "设备连接超时，请重试"),
    UNBOUND(LABEL_UNBOUND, "设备未绑定，请联系商家绑定后再使用"),
    DISABLED(LABEL_DISABLED, "设备已停用，请联系商家处理"),
    OFFLINE(
        LABEL_OFFLINE,
        "设备离线，请检查设备是否通电（若刚通电需要等待约3分钟设备才可联网完成）",
    ),
    FAULT_CONTACT(LABEL_FAULT, "设备故障，请联系商家处理"),
    FAULT(LABEL_FAULT, "设备故障，请更换设备使用"),
    ABNORMAL(LABEL_ABNORMAL, "设备故障，请更换设备使用"),
}

/** `deviceErrorCode` → 语义分类唯一入口。 */
internal fun penguinLifeDeviceErrorCodeClass(
    deviceErrorCode: String?,
): PenguinLifeDeviceErrorCodeClass {
    val normalized = deviceErrorCode?.trim().orEmpty()
    if (normalized.isEmpty() || normalized == "0") {
        return PenguinLifeDeviceErrorCodeClass.IDLE
    }
    return when (normalized) {
        "2", "4109" -> PenguinLifeDeviceErrorCodeClass.IN_USE
        "7" -> PenguinLifeDeviceErrorCodeClass.RESERVED
        "-100" -> PenguinLifeDeviceErrorCodeClass.TIMEOUT
        "4000" -> PenguinLifeDeviceErrorCodeClass.UNBOUND
        "4111", "4112" -> PenguinLifeDeviceErrorCodeClass.DISABLED
        "4204" -> PenguinLifeDeviceErrorCodeClass.OFFLINE
        "4107" -> PenguinLifeDeviceErrorCodeClass.FAULT_CONTACT
        "4103", "4110", "4201", "4202" -> PenguinLifeDeviceErrorCodeClass.FAULT
        else -> PenguinLifeDeviceErrorCodeClass.ABNORMAL
    }
}

/** 将 `goods/normal/details` 的 `deviceErrorCode` 精简为主页 metric 短文案；未知码返回「异常」。 */
internal fun penguinLifeDeviceStatusLabel(deviceErrorCode: String?): String =
    penguinLifeDeviceErrorCodeClass(deviceErrorCode).label
