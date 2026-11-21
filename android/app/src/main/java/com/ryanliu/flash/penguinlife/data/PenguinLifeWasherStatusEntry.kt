package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevice
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig

/** 洗衣机品类码（`goods/normal/details` 的 `categoryCode`）。 */
internal val WASHER_CATEGORY_CODE = PenguinLifeApiConfig.CATEGORY_CODE_WASHER

/**
 * 设备状态卡条目：同一次 `goods/normal/details` 的展示短文案 + 深链字段。
 *
 * @property label 主页 metric 短文案（如「空闲」）。
 * @property imei 机身号。
 * @property categoryCode 品类码（洗衣机 `00`）。
 * @property deviceErrorCode 原始错误码。
 */
internal data class PenguinLifeWasherStatusEntry(
    val label: String,
    val imei: String?,
    val categoryCode: String?,
    val deviceErrorCode: String?,
) {
    val isWasherCategory: Boolean
        get() = categoryCode?.trim().orEmpty() == WASHER_CATEGORY_CODE
}

/** 由 details 快照构建状态条目；与主页 label 同源，不做二次请求。 */
internal fun PenguinLifeWasherDevice.toWasherStatusEntry(): PenguinLifeWasherStatusEntry =
    PenguinLifeWasherStatusEntry(
        label = penguinLifeDeviceStatusLabel(deviceErrorCode),
        imei = imei?.trim()?.takeIf { it.isNotEmpty() },
        categoryCode = categoryCode.trim().takeIf { it.isNotEmpty() },
        deviceErrorCode = deviceErrorCode,
    )
