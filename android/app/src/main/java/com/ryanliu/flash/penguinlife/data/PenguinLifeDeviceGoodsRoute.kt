package com.ryanliu.flash.penguinlife.data

/** 开阀前分路（details 设备码与主页 Toast 共用）。 */
internal sealed interface PenguinLifeDeviceGoodsRoute {
    /** 设备码为空 / `0`；可进入解锁。 */
    data object Available : PenguinLifeDeviceGoodsRoute

    /** 远端硬不可用（离线/停用/故障等）；展示 [message]。 */
    data class BlockedTip(
        val message: String,
    ) : PenguinLifeDeviceGoodsRoute
}

/** 设备不可用时的用户文案：优先服务端原文，否则按错误码硬编码。 */
internal fun penguinLifeDeviceGoodsUserMessage(
    deviceErrorCode: String?,
    deviceErrorMsg: String?,
): String {
    val trimmedMsg = deviceErrorMsg?.trim().orEmpty()
    if (trimmedMsg.isNotEmpty()) {
        return trimmedMsg
    }
    return when (deviceErrorCode?.trim().orEmpty()) {
        "2", "4109" -> MSG_IN_USE
        "7" -> MSG_RESERVED
        "-100" -> MSG_TIMEOUT
        "4000" -> MSG_UNBOUND
        "4107" -> MSG_FAULT_CONTACT
        "4111" -> MSG_DISABLED
        "4204" -> MSG_OFFLINE
        else -> MSG_GENERIC_FAULT
    }
}

private const val MSG_IN_USE = "设备工作中，请更换设备使用"
private const val MSG_RESERVED = "设备被预约，请更换设备使用"
private const val MSG_TIMEOUT = "连接超时了"
private const val MSG_UNBOUND = "设备未绑定，请联系商家绑定后再使用"
private const val MSG_FAULT_CONTACT = "设备故障，请联系商家处理"
private const val MSG_DISABLED = "设备已停用，请联系商家处理"
private const val MSG_OFFLINE =
    "设备离线，请检查设备是否通电（若刚通电需要等待约3分钟设备才可联网完成）"
private const val MSG_GENERIC_FAULT = "设备故障，请更换设备使用"

/** `deviceErrorCode` 空 / `0` 视为可开阀。 */
internal fun PenguinLifeGoodsDetailSnapshot.isDeviceAvailable(): Boolean {
    val normalized = deviceErrorCode?.trim().orEmpty()
    return normalized.isEmpty() || normalized == "0"
}

/** details「使用中」软码：可能他人在用，也可能是自己未结束的会话，由 water/sync 区分。 */
internal fun PenguinLifeGoodsDetailSnapshot.isSoftDeviceInUse(): Boolean {
    val normalized = deviceErrorCode?.trim().orEmpty()
    return normalized == "2" || normalized == "4109"
}

/** 是否饮水机（严格：`categoryCode == 04`）。 */
internal fun PenguinLifeGoodsDetailSnapshot.isWaterDispenser(): Boolean =
    categoryCode == CATEGORY_CODE_WATER

private const val CATEGORY_CODE_WATER = "04"

/** details 快照 → 开阀分路（软占用「使用中」不拦截，由 water/sync workStatus 区分自用/他用）。 */
internal fun PenguinLifeGoodsDetailSnapshot.resolveGoodsRoute(): PenguinLifeDeviceGoodsRoute =
    when {
        isDeviceAvailable() -> {
            PenguinLifeDeviceGoodsRoute.Available
        }

        isSoftDeviceInUse() -> {
            PenguinLifeDeviceGoodsRoute.Available
        }

        else -> {
            PenguinLifeDeviceGoodsRoute.BlockedTip(
                message =
                    penguinLifeDeviceGoodsUserMessage(
                        deviceErrorCode = deviceErrorCode,
                        deviceErrorMsg = deviceErrorMsg,
                    ),
            )
        }
    }

/** 软占用文案；仅在 Fresh 开阀且非 Resume 时使用。 */
internal fun PenguinLifeGoodsDetailSnapshot.softInUseMessage(): String? =
    if (isSoftDeviceInUse()) {
        penguinLifeDeviceGoodsUserMessage(
            deviceErrorCode = deviceErrorCode,
            deviceErrorMsg = deviceErrorMsg,
        )
    } else {
        null
    }
