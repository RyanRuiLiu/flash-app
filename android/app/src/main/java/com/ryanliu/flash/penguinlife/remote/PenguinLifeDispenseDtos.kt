package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/** 可空字符串的弱 schema 解码：数字/布尔/字符串原文转为文本，null 保持 null。 */
internal object PenguinLifeFlexibleNullableStringSerializer : KSerializer<String?> {
    override val descriptor =
        PrimitiveSerialDescriptor("PenguinLifeFlexibleNullableString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String? =
        when (val element = (decoder as JsonDecoder).decodeJsonElement()) {
            is JsonNull -> null
            is JsonPrimitive -> element.content
            else -> element.toString()
        }

    override fun serialize(
        encoder: Encoder,
        value: String?,
    ) {
        (encoder as JsonEncoder).encodeJsonElement(value?.let(::JsonPrimitive) ?: JsonNull)
    }
}

/** `POST /goods/normal/details` 成功 `data`（设备域共用）。 */
@Serializable
internal data class PenguinLifeGoodsDetailDto(
    val goodsId: Long,
    val name: String? = null,
    val categoryCode: String? = null,
    val orgId: Long? = null,
    val imei: String? = null,
    val shopId: String? = null,
    val machineId: String? = null,
    val payment: String? = null,
    @Serializable(with = PenguinLifeFlexibleNullableStringSerializer::class)
    val deviceErrorCode: String? = null,
    val deviceErrorMsg: String? = null,
    val extAttr: String? = null,
    val supportAppUserFinish: Boolean = false,
    val payTypes: List<Int>? = null,
    val tradeMain: Int? = null,
    val announcementContent: String? = null,
)

/** `POST /goods/normal/skus` 成功 `data[]` 单项（设备域共用）。 */
@Serializable
internal data class PenguinLifeGoodsSkuDto(
    val skuId: Long,
    val name: String? = null,
    val feature: String? = null,
    val price: String? = null,
    val discountPrice: String? = null,
    val vipDiscountPrice: String? = null,
    val unit: String? = null,
    val extAttr: String? = null,
    val attach: Int? = null,
    val defaultModel: Boolean? = null,
    val scanAvailable: Boolean? = null,
    val stockState: Int? = null,
)

/** `POST /shop/outline/v2` 成功 `data`。 */
@Serializable
internal data class PenguinLifeShopOutlineDto(
    val lat: Double? = null,
    val lng: Double? = null,
)

/** `POST /goods/water/unlock` 成功 `data`。 */
@Serializable
internal data class PenguinLifeWaterUnlockDto(
    val msgId: String? = null,
    val orderNo: String? = null,
)

/** `POST /machine/msg/sync` 成功 `data`（可为 null）。 */
@Serializable
internal data class PenguinLifeWaterMsgSyncDto(
    val state: String? = null,
    val code: String? = null,
)

/** `POST /goods/water/sync` 成功 `data`（可为 null；amount 服务端可能回数字）。 */
@Serializable
internal data class PenguinLifeWaterSyncDto(
    val status: Int? = null,
    val workStatus: Int? = null,
    @Serializable(with = PenguinLifeFlexibleNullableStringSerializer::class)
    val amount: String? = null,
    val identify: String? = null,
)

/** `POST /order/afterPay/creating` 成功 `data`。 */
@Serializable
internal data class PenguinLifeAfterPayCreatingDto(
    val orderId: String? = null,
    val orderNo: String? = null,
    val orderStatus: Int? = null,
    val payType: String? = null,
)

/** `POST /order/sync` 成功 `data`（可为 null）。 */
@Serializable
internal data class PenguinLifeOrderSyncDto(
    @Serializable(with = PenguinLifeFlexibleNullableStringSerializer::class)
    val code: String? = null,
    val messageId: String? = null,
)

/** 弱 schema 快照的统一解码入口：`data` 缺失或为 null 按业务失败处理。 */
internal inline fun <reified T> PenguinLifeApiEnvelope.decodeData(): T {
    val element =
        data
            ?: throw PenguinLifeError.Business(code, msg.orEmpty())
    if (element is JsonNull) {
        throw PenguinLifeError.Business(code, msg.orEmpty())
    }
    return PenguinLifeJson.decodeFromJsonElement(element)
}

/** `data` 可空信封的解码：缺失或为 null 返回 null。 */
internal inline fun <reified T> PenguinLifeApiEnvelope.decodeDataOrNull(): T? =
    when (val element = data) {
        null, is JsonNull -> null
        else -> PenguinLifeJson.decodeFromJsonElement(element)
    }
