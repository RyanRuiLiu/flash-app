package com.ryanliu.flash.penguinlife.data.washer

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 洗衣机 `trade/preview/v4` 与 `trade/create` 的 `items` JSON。 */
internal fun buildWasherItemsJson(session: PenguinLifeWasherSession): String {
    val sku = session.selectedSku ?: return "[]"
    val items =
        buildJsonArray {
            add(
                buildJsonObject {
                    put(FIELD_AMOUNT, "1")
                    put(FIELD_GOODS_ID, session.device.goodsId)
                    put(FIELD_NUM, "1")
                    put(FIELD_PRICE, "")
                    put(FIELD_SKU_ID, sku.skuId)
                    put(FIELD_SOLD_TYPE, "1")
                },
            )
            session.selectedAttachItems.forEach { item ->
                add(
                    buildJsonObject {
                        put(FIELD_AMOUNT, item.copies.coerceAtLeast(1).toString())
                        put(FIELD_GOODS_ID, item.goodsId)
                        put(FIELD_NUM, "1")
                        put(FIELD_PRICE, "")
                        put(FIELD_SKU_ID, item.skuId)
                        put(FIELD_SOLD_TYPE, "1")
                    },
                )
            }
        }
    return items.toString()
}

/** `forbiddenPromotions`；`orgId` 缺失时返回空数组。 */
internal fun buildWasherForbiddenPromotions(orgId: String?): String {
    if (orgId.isNullOrBlank()) {
        return "[]"
    }
    val promotions =
        buildJsonArray {
            add(
                buildJsonObject {
                    put(FIELD_ASSET_ID, "0")
                    put(FIELD_OLD_PROMOTION_ID, OLD_PROMOTION_ID)
                    put(FIELD_ORG_ID, orgId)
                    put(FIELD_PROMOTION_ID, "0")
                    put(FIELD_PROMOTION_TYPE, PROMOTION_TYPE)
                },
            )
        }
    return promotions.toString()
}

private const val OLD_PROMOTION_ID = "3482"
private const val PROMOTION_TYPE = "4"
private const val FIELD_AMOUNT = "amount"
private const val FIELD_GOODS_ID = "goodsId"
private const val FIELD_NUM = "num"
private const val FIELD_PRICE = "price"
private const val FIELD_SKU_ID = "skuId"
private const val FIELD_SOLD_TYPE = "soldType"
private const val FIELD_ASSET_ID = "assetId"
private const val FIELD_OLD_PROMOTION_ID = "oldPromotionId"
private const val FIELD_ORG_ID = "orgId"
private const val FIELD_PROMOTION_ID = "promotionId"
private const val FIELD_PROMOTION_TYPE = "promotionType"
