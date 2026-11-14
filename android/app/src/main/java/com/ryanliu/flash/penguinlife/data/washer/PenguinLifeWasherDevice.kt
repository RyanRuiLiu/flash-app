package com.ryanliu.flash.penguinlife.data.washer

/** `goods/normal/details` 的洗衣机快照。 */
data class PenguinLifeWasherDevice(
    val goodsId: String,
    val name: String?,
    val categoryCode: String,
    val imei: String?,
    val orgId: String?,
    val shopId: String?,
    val machineId: String?,
    val payment: String?,
    val tradeMain: Int?,
    val payTypes: List<Int>,
    val deviceErrorCode: String?,
    val deviceErrorMsg: String?,
    val announcementContent: String?,
)

/** 洗衣机 SKU（`goods/normal/skus`）。 */
data class PenguinLifeWasherSku(
    val skuId: String,
    val name: String?,
    val feature: String?,
    val price: String?,
    val discountPrice: String?,
    val vipDiscountPrice: String?,
    val unit: String?,
    val attach: Int?,
    val defaultModel: Boolean,
    val scanAvailable: Boolean,
    val stockState: Int?,
    val extAttrJson: String?,
)

/** 附加商品（`goods/attachList/v3`）；`copies` 作为下单 `amount`，不做数量加减。 */
data class PenguinLifeWasherAttachItem(
    val goodsId: String,
    val skuId: String,
    val categoryCode: String?,
    val categoryName: String?,
    val name: String?,
    val price: String?,
    val isDefault: Boolean,
    val copies: Int,
    val description: String?,
)
