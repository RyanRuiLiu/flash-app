package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig

/** 开阀前分路（details 设备码与主页 Toast 共用）。 */
internal sealed interface PenguinLifeDeviceGoodsRoute {
    /** 设备码为空 / `0`；可进入解锁。 */
    data object Available : PenguinLifeDeviceGoodsRoute

    /** 远端硬不可用（离线/停用/故障等）；展示 [message]。 */
    data class BlockedTip(
        val message: String,
    ) : PenguinLifeDeviceGoodsRoute
}

/** 设备不可用时的用户文案：优先服务端原文，否则按错误码分类长文案。 */
internal fun penguinLifeDeviceGoodsUserMessage(
    deviceErrorCode: String?,
    deviceErrorMsg: String?,
): String {
    val trimmedMsg = deviceErrorMsg?.trim().orEmpty()
    if (trimmedMsg.isNotEmpty()) {
        return trimmedMsg
    }
    return penguinLifeDeviceErrorCodeClass(deviceErrorCode).userMessage
}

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
    categoryCode == PenguinLifeApiConfig.CATEGORY_CODE_WATER_DISPENSER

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
