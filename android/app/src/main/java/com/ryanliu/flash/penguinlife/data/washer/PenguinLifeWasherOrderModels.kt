package com.ryanliu.flash.penguinlife.data.washer

/** `trade/preview/v4` 领域快照；`tradeType=1` 主 SKU，`2` 组合单。 */
data class PenguinLifeWasherPreview(
    val tradeType: Int,
    val originPrice: String?,
    val discountPrice: String?,
    val realPrice: String?,
    val items: List<PenguinLifeWasherPreviewItem>,
    val promotionsJson: String?,
)

/** 预览商品项；`goodsCategory=00` 为主洗衣机，`1001`/`1002` 为附加商品。 */
data class PenguinLifeWasherPreviewItem(
    val goodsId: String,
    val skuId: String,
    val goodsCategory: String?,
    val name: String?,
    val realPrice: String?,
    val amount: String?,
)

/** `trade/create` 领域结果；组合单时 `combineNo` 非空，`subOrders` 为子订单。 */
data class PenguinLifeWasherCreatedOrder(
    val tradeType: Int,
    val tradeNo: String,
    val orderId: String?,
    val combineNo: String?,
    val subOrders: List<PenguinLifeWasherSubOrder>,
)

/** 组合单子订单。 */
data class PenguinLifeWasherSubOrder(
    val tradeType: Int,
    val tradeNo: String,
    val orderId: String,
)

/** `trade/combine/detail` 领域快照；洗衣机子订单按 `goodsCategory=00` 识别。 */
data class PenguinLifeWasherCombineDetail(
    val combineNo: String,
    val washerOrder: PenguinLifeWasherOrderSnapshot?,
    val addonOrders: List<PenguinLifeWasherOrderSnapshot>,
)

/** `orderStatus` 取值：0=待支付、1=已失效、2=使用中、3=已完成、4=退款中、5=已退款。 */
object PenguinLifeWasherOrderStatus {
    const val PENDING = 0
    const val INVALID = 1
    const val RUNNING = 2
    const val COMPLETED = 3
    const val REFUNDING = 4
    const val REFUNDED = 5

    /** 订单已终结（不可再进入使用中）：已失效、已完成、已退款。 */
    fun isTerminal(status: Int): Boolean =
        status == INVALID || status == COMPLETED || status == REFUNDED
}

/** 单个订单/子订单的运行快照。 */
data class PenguinLifeWasherOrderSnapshot(
    val orderNo: String,
    val orderId: String?,
    val orderType: Int?,
    val orderStatus: Int?,
    val completeTime: String?,
    val machineFunctionName: String?,
    val markMinutes: Int?,
    val payPrice: String?,
    val itemCategories: List<String>,
)

/** 支付渠道；支付宝为 `method=13`。 */
data class PenguinLifeWasherPayChannel(
    val method: Int,
    val methodName: String?,
    val defaultFlag: Boolean,
    val useStatus: Boolean,
    val sort: Int?,
)

/** `pay/unify/prePay` 结果。 */
data class PenguinLifeWasherPrePay(
    val exist: Boolean,
    val prepayParam: String,
    val payTypeList: List<Int>?,
    val payNo: String?,
    val gateway: String?,
)

/** `trade/check_device_status` 结果；`msgId` 用于 `machine/sync` 轮询。 */
data class PenguinLifeWasherHealth(
    val msgId: String?,
    val health: Boolean,
    val faultDesc: String?,
)
