package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.Serializable

/**
 * `goods/scan/v2` 成功信封 `data`（ScanV2Bean）。
 *
 * 字段对齐 `water-openapi.yaml` · examples · `captureWaterDevice`（scan/v2）。
 */
@Serializable
internal data class PenguinLifeScanV2Dto(
    val id: String,
    val categoryCode: String,
    val categoryName: String? = null,
)
