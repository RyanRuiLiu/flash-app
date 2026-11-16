package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeScanV2Dto

/** `goods/scan/v2` 识别结果：设备 id 与品类。 */
data class PenguinLifeScanV2Result(
    val goodsId: String,
    val categoryCode: String,
    val categoryName: String?,
) {
    /** 是否饮水机（严格：`categoryCode == 04`）。 */
    val isWaterDispenser: Boolean
        get() = categoryCode == PenguinLifeApiConfig.CATEGORY_CODE_WATER_DISPENSER
}

/** `goods/scan/v2` 响应 → 识别结果。 */
internal fun PenguinLifeScanV2Dto.toScanV2Result(): PenguinLifeScanV2Result =
    PenguinLifeScanV2Result(
        goodsId = id,
        categoryCode = categoryCode,
        categoryName = categoryName,
    )
