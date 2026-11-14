package com.ryanliu.flash.penguinlife.remote

import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherAttachItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevice
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreview
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreviewItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSku

/** `goods/normal/details` → 洗衣机领域快照。 */
internal fun PenguinLifeGoodsDetailDto.toWasherDevice(): PenguinLifeWasherDevice =
    PenguinLifeWasherDevice(
        goodsId = goodsId.toString(),
        name = name,
        categoryCode = categoryCode.orEmpty(),
        imei = imei,
        orgId = orgId?.toString(),
        shopId = shopId,
        machineId = machineId,
        payment = payment,
        tradeMain = tradeMain,
        payTypes = payTypes.orEmpty(),
        deviceErrorCode = deviceErrorCode,
        deviceErrorMsg = deviceErrorMsg,
        announcementContent = announcementContent,
    )

/** `goods/normal/skus` → 洗衣机 SKU。 */
internal fun PenguinLifeGoodsSkuDto.toWasherSku(): PenguinLifeWasherSku =
    PenguinLifeWasherSku(
        skuId = skuId.toString(),
        name = name,
        feature = feature,
        price = price,
        discountPrice = discountPrice,
        vipDiscountPrice = vipDiscountPrice,
        unit = unit,
        attach = attach,
        defaultModel = defaultModel == true,
        scanAvailable = scanAvailable != false,
        stockState = stockState,
        extAttrJson = extAttr,
    )

/** `goods/attachList/v3` → 附加商品。 */
internal fun PenguinLifeWasherAttachItemDto.toDomain(): PenguinLifeWasherAttachItem =
    PenguinLifeWasherAttachItem(
        goodsId = goodsId.toString(),
        skuId = skuId.toString(),
        categoryCode = categoryCode,
        categoryName = categoryName,
        name = name,
        price = price,
        isDefault = isDefault,
        copies = copies,
        description = description,
    )

/** `trade/preview/v4` → 预览。 */
internal fun PenguinLifeWasherPreviewDto.toDomain(): PenguinLifeWasherPreview =
    PenguinLifeWasherPreview(
        tradeType = tradeType,
        originPrice = originPrice,
        discountPrice = discountPrice,
        realPrice = realPrice,
        items = items.map { item -> item.toDomain() },
        promotionsJson = promotions.takeIf { it.isNotEmpty() }?.toString(),
    )

internal fun PenguinLifeWasherPreviewItemDto.toDomain(): PenguinLifeWasherPreviewItem =
    PenguinLifeWasherPreviewItem(
        goodsId = goodsId.toString(),
        skuId = skuId.toString(),
        goodsCategory = goodsCategory,
        name = skuNameForOther ?: skuName,
        realPrice = realPrice,
        amount = amount,
    )
