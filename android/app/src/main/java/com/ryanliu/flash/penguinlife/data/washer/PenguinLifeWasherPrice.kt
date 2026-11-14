package com.ryanliu.flash.penguinlife.data.washer

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 本地估算应付金额：洗衣 SKU（优先优惠价）+ 已选附加商品。
 *
 * 最终金额仍以服务端 `trade/preview/v4` 为准；本地值只用于选程序页按钮。
 */
internal fun penguinLifeWasherEstimatedPrice(
    sku: PenguinLifeWasherSku?,
    attachItems: List<PenguinLifeWasherAttachItem>,
): String? {
    val skuPrice =
        sku?.discountPrice?.takeIf { it.isNotBlank() }
            ?: sku?.price?.takeIf { it.isNotBlank() }
    val values =
        (listOfNotNull(skuPrice) + attachItems.map { item -> item.price.orEmpty() })
            .map { raw -> raw.toBigDecimalOrNull() }
    if (skuPrice == null || values.any { value -> value == null }) {
        return null
    }
    val total = values.filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add)
    return total.setScale(2, RoundingMode.HALF_UP).toPlainString()
}
