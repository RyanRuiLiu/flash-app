package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import timber.log.Timber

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
    val promotions =
        buildJsonArray {
            washerForbiddenEntry(orgId)?.let { entry -> add(entry) }
        }
    return promotions.toString()
}

/**
 * 截取模式重算用 `promotions`：preview 响应的优惠项按选择规则映射为请求条目；
 * `promotionsJson` 缺失或不可解析时返回空数组。
 */
internal fun buildWasherReselectedPromotionsJson(promotionsJson: String?): String =
    buildJsonArray {
        parseWasherPromotionOptions(promotionsJson)
            .filter { option -> option.isSelectedForOrder() }
            .forEach { option -> add(option.toRequestEntry()) }
    }.toString()

/**
 * 截取模式下单用 `promotions`：同选择规则（券 + 积分实付最优净价，实测多次复现）
 * + type-4 排除条目（现金支付不耗小票）；`promotionsJson` 缺失时回落排除表形态。
 */
internal fun buildWasherCreatePromotionsJson(
    promotionsJson: String?,
    orgId: String?,
): String =
    buildJsonArray {
        parseWasherPromotionOptions(promotionsJson)
            .filter { option -> option.isSelectedForOrder() }
            .forEach { option -> add(option.toRequestEntry()) }
        washerForbiddenEntry(orgId)?.let { entry -> add(entry) }
    }.toString()

/** 优惠项选择规则：已选中项 + 可用积分项（type 8）。 */
private fun WasherPromotionOption.isSelectedForOrder(): Boolean =
    isUsed || (promotionType == POINTS_PROMOTION_TYPE && isAvailable)

private fun parseWasherPromotionOptions(promotionsJson: String?): List<WasherPromotionOption> =
    runCatching {
        PenguinLifeJson
            .decodeFromString(JsonArray.serializer(), promotionsJson.orEmpty())
            .flatMap { element ->
                element
                    .takeIf { it is JsonObject }
                    ?.let {
                        PenguinLifeJson.decodeFromJsonElement(
                            WasherPromotionGroup.serializer(),
                            it,
                        )
                    }?.options
                    .orEmpty()
            }
    }.onFailure { error ->
        Timber.w(error, "促销选项解析失败，按空选项处理")
    }.getOrDefault(emptyList())

private fun washerForbiddenEntry(orgId: String?): JsonObject? =
    orgId.takeIf { !it.isNullOrBlank() }?.let { value ->
        buildJsonObject {
            put(FIELD_ASSET_ID, "0")
            put(FIELD_OLD_PROMOTION_ID, OLD_PROMOTION_ID)
            put(FIELD_ORG_ID, value)
            put(FIELD_PROMOTION_ID, "0")
            put(FIELD_PROMOTION_TYPE, PROMOTION_TYPE)
        }
    }

private fun WasherPromotionOption.toRequestEntry(): JsonObject =
    buildJsonObject {
        put(FIELD_PROMOTION_ID, promotionId.toString())
        put(FIELD_PROMOTION_TYPE, promotionType.toString())
        put(FIELD_ASSET_ID, assetId.toString())
        put(FIELD_OLD_PROMOTION_ID, oldPromotionId)
        put(FIELD_ORG_ID, orgId.toString())
    }

/** preview 响应的单个优惠分组（仅需 options）。 */
@Serializable
private data class WasherPromotionGroup(
    val options: List<WasherPromotionOption> = emptyList(),
)

/** preview 响应的单个优惠选项；数字字段服务端均以 JSON 数值下发。 */
@Serializable
private data class WasherPromotionOption(
    val promotionId: Long = 0,
    val promotionType: Int = 0,
    val assetId: Long = 0,
    val oldPromotionId: String = "",
    val orgId: Long = 0,
    val isAvailable: Boolean = false,
    val isUsed: Boolean = false,
)

private const val OLD_PROMOTION_ID = "3482"
private const val PROMOTION_TYPE = "4"
private const val POINTS_PROMOTION_TYPE = 8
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
