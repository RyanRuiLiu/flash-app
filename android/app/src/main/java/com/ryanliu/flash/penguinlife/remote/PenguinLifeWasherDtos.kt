package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** `goods/attachList/v3` 成功信封 `data[]` 单项。 */
@Serializable
internal data class PenguinLifeWasherAttachItemDto(
    val goodsId: Long,
    val skuId: Long,
    val categoryCode: String? = null,
    val categoryName: String? = null,
    val name: String? = null,
    val price: String? = null,
    val isDefault: Boolean = false,
    val copies: Int = 1,
    val description: String? = null,
)

/** `trade/preview/v4` 成功信封 `data`。 */
@Serializable
internal data class PenguinLifeWasherPreviewDto(
    val tradeType: Int = 1,
    val originPrice: String? = null,
    val discountPrice: String? = null,
    val realPrice: String? = null,
    val items: List<PenguinLifeWasherPreviewItemDto> = emptyList(),
    val promotions: List<JsonElement> = emptyList(),
)

/** `trade/preview/v4` 的单个商品项。 */
@Serializable
internal data class PenguinLifeWasherPreviewItemDto(
    val goodsId: Long,
    val skuId: Long,
    val skuName: String? = null,
    val goodsCategory: String? = null,
    val amount: String? = null,
    val num: Int? = null,
    val realPrice: String? = null,
    val skuNameForOther: String? = null,
)

/**
 * `trade/create` 成功信封 `data`。
 *
 * 组合单时 `tradeNo` 是 combineNo，`tradeCreateResultDtos` 为子订单。
 */
@Serializable
internal data class PenguinLifeWasherCreateDto(
    val tradeType: Int = 1,
    val tradeNo: String = "",
    val orderId: String? = null,
    val tradeCreateResultDtos: List<PenguinLifeWasherSubOrderDto> = emptyList(),
) {
    /** 组合单号；主 SKU 为 null。 */
    val combineNo: String?
        get() = tradeNo.takeIf { tradeType == 2 && it.isNotBlank() }
}

/** `tradeCreateResultDtos[]` 单项。 */
@Serializable
internal data class PenguinLifeWasherSubOrderDto(
    val tradeType: Int = 1,
    val tradeNo: String = "",
    val orderId: String = "",
)

/** `trade/combine/detail` 成功信封 `data`。 */
@Serializable
internal data class PenguinLifeWasherCombineDetailDto(
    val tradeOrders: List<PenguinLifeWasherCombineOrderDto> = emptyList(),
)

/** `trade/combine/detail.tradeOrders[]` 单项。 */
@Serializable
internal data class PenguinLifeWasherCombineOrderDto(
    val orderNo: String = "",
    val orderType: Int? = null,
    val status: Int? = null,
    val oldOrder: PenguinLifeWasherOldOrderDto? = null,
    val tradeOrderItems: List<PenguinLifeWasherCombineItemDto> = emptyList(),
    val realPrice: String? = null,
)

/** `trade/combine/detail.tradeOrders[].oldOrder`。 */
@Serializable
internal data class PenguinLifeWasherOldOrderDto(
    val orderStatus: Int? = null,
)

/** `trade/combine/detail.tradeOrders[].tradeOrderItems[]` 单项。 */
@Serializable
internal data class PenguinLifeWasherCombineItemDto(
    val goodsCategory: String? = null,
    val skuName: String? = null,
    val skuInfo: JsonElement? = null,
    val realPrice: String? = null,
    val compleTime: String? = null,
)

/** `order/detail` 成功信封 `data`。 */
@Serializable
internal data class PenguinLifeWasherOrderDto(
    val id: String? = null,
    val orderNo: String? = null,
    val orderType: Int? = null,
    val orderStatus: Int? = null,
    val completeTime: String? = null,
    val markMinutes: Int? = null,
    val machineFunctionName: String? = null,
    val payPrice: String? = null,
    val tradeOrderItem: List<PenguinLifeWasherCombineItemDto> = emptyList(),
)

/** `payChannelRoute/prePay` 与 `againPay` 的渠道项。 */
@Serializable
internal data class PenguinLifeWasherPayChannelDto(
    val method: Int,
    val methodName: String? = null,
    val defaultFlag: Boolean = false,
    val useStatus: Boolean = false,
    val sort: Int? = null,
)

/** `pay/unify/prePay` 成功信封 `data`。 */
@Serializable
internal data class PenguinLifeWasherPrePayDto(
    val exist: Boolean = false,
    val prepayParam: String = "",
    val payTypeList: List<Int>? = null,
    val payNo: String? = null,
    val gateway: String? = null,
)

/** `pay/unify/pay` 成功信封 `data`。 */
@Serializable
internal data class PenguinLifeWasherPayDto(
    val orderId: String? = null,
    val orderNo: String? = null,
)

/** `trade/check_device_status` 成功信封 `data`。 */
@Serializable
internal data class PenguinLifeWasherHealthDto(
    val msgId: String? = null,
    val health: Boolean = false,
    val faultDesc: String? = null,
)
