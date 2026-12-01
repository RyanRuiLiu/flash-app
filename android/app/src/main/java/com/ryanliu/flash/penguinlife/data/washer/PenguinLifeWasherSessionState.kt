package com.ryanliu.flash.penguinlife.data.washer

/**
 * 洗衣机选程序/支付流程的完整会话数据。
 *
 * 所有阶段共享同一份选择与订单引用；状态只决定当前步骤。
 */
data class PenguinLifeWasherSession(
    val goodsId: String,
    val deviceName: String,
    val imei: String,
    val device: PenguinLifeWasherDevice,
    val skus: List<PenguinLifeWasherSku>,
    val attachItems: List<PenguinLifeWasherAttachItem>,
    val selectedSkuId: String? = null,
    val selectedAttachSkuIds: Set<String> = emptySet(),
    val preview: PenguinLifeWasherPreview? = null,
    val createdOrder: PenguinLifeWasherCreatedOrder? = null,
    val washerOrder: PenguinLifeWasherOrderSnapshot? = null,
    /** 截取模式支付链会话 token（星火分配）；null 走本人会话。进程内随会话存在。 */
    val payToken: String? = null,
    /** 支付方式；取价格后按渠道与实付金额确定。 */
    val payMethod: PenguinLifeWasherPayMethod? = null,
) {
    val selectedSku: PenguinLifeWasherSku?
        get() = skus.firstOrNull { sku -> sku.skuId == selectedSkuId }

    val selectedAttachItems: List<PenguinLifeWasherAttachItem>
        get() = attachItems.filter { item -> item.skuId in selectedAttachSkuIds }

    val payPrice: String?
        get() = preview?.realPrice ?: preview?.discountPrice

    /** 选程序页本地估算金额；最终金额以服务端 preview 为准。 */
    val estimatedPrice: String?
        get() = penguinLifeWasherEstimatedPrice(selectedSku, selectedAttachItems)

    /** 支付/支付状态查询使用的订单号：组合单用 combineNo。 */
    val paymentOrderNo: String
        get() = createdOrder?.combineNo ?: createdOrder?.tradeNo.orEmpty()

    /** 启动确认使用的订单号：组合单用洗衣机子订单。 */
    val startOrderNo: String?
        get() = washerOrder?.orderNo ?: createdOrder?.tradeNo

    /** 运行详情使用的订单 id：组合单用洗衣机子订单。 */
    val detailOrderId: String?
        get() = washerOrder?.orderId ?: createdOrder?.orderId ?: createdOrder?.tradeNo
}

/** 洗衣机流程状态；UI 只 collect，不在 Composable 内推导。 */
sealed interface PenguinLifeWasherSessionState {
    data object Idle : PenguinLifeWasherSessionState

    data class LoadingDevice(
        val goodsId: String,
        val deviceName: String,
    ) : PenguinLifeWasherSessionState

    data class SelectingSku(
        val session: PenguinLifeWasherSession,
        val errorMessage: String? = null,
        /** 后台补缺失测价（token/preview/渠道）进行中：按钮转圈、行不禁用。 */
        val priceLoading: Boolean = false,
        /** 多账号比价进行中：按钮显示进度与当前最低价，仍可点击。 */
        val compareRunning: Boolean = false,
        val compareIndex: Int = 0,
        val compareTotal: Int = 0,
        /** 比价全部失败且无价格：按钮提示重新获取价格。 */
        val priceFailed: Boolean = false,
        /** 点击后、进入前台忙态前的提交文案；null 表示未提交。 */
        val submittingLabel: String? = null,
    ) : PenguinLifeWasherSessionState

    data class CheckingDevice(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class CheckingLocation(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class CreatingOrder(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class Paying(
        val session: PenguinLifeWasherSession,
        val payment: PenguinLifeWasherPrePay,
    ) : PenguinLifeWasherSessionState

    /** 0 元单余额支付；无第三方 SDK 跳转。 */
    data class PayingBalance(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class PollingPayStatus(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class Starting(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class LoadingOrderDetail(
        val session: PenguinLifeWasherSession,
    ) : PenguinLifeWasherSessionState

    data class Running(
        val session: PenguinLifeWasherSession,
        val order: PenguinLifeWasherOrderSnapshot?,
        val message: String? = null,
    ) : PenguinLifeWasherSessionState

    data class Completed(
        val session: PenguinLifeWasherSession,
        val order: PenguinLifeWasherOrderSnapshot,
    ) : PenguinLifeWasherSessionState

    /** 仅整页无内容（设备加载失败）时出现；有设备内容的失败回 SelectingSku + Toast。 */
    data class Failed(
        val session: PenguinLifeWasherSession?,
        val message: String,
    ) : PenguinLifeWasherSessionState
}

/** 洗衣机流程用户文案。 */
object PenguinLifeWasherSessionCopy {
    const val LOAD_FAILED = "设备信息加载失败，请重试"
    const val SELECT_SKU = "请先选择洗衣类型"
    const val PREVIEW_FAILED = "价格获取失败，请重试"
    const val PRICE_MISSING = "未获取到应付金额，请重试"
    const val NO_ALIPAY = "当前设备不支持支付宝支付"
    const val HEALTH_FAILED = "设备当前不可用"
    const val HEALTH_TIMEOUT = "设备状态检查超时，请重试"
    const val LOCATION_CHECK_FAILED = "定位检查失败，请重试"
    const val LOCATION_REQUIRED = "该设备需要位置信息，暂不支持"
    const val CREATE_FAILED = "创建订单失败，请重试"
    const val COMBINE_DETAIL_FAILED = "订单信息解析失败，请重试"
    const val PREPAY_FAILED = "支付参数获取失败，请重试"
    const val PAY_CANCELLED = "支付已取消，可继续支付"
    const val PAY_FAILED = "支付失败，请重试"
    const val PAY_STATUS_TIMEOUT = "支付结果确认中，请稍后重试"
    const val START_FAILED = "启动失败，请重试"
    const val DETAIL_FAILED = "订单状态加载失败，可稍后刷新"
    const val WASHER_STARTED = "洗衣机已启动，可返回主页查看状态"
    const val WASHER_DONE = "本次洗衣已完成"
    const val WASHER_FAULT = "设备异常"
    const val MISSING_IMEI = "无法获取设备编号"

    /** 点击后、进入前台忙态前的提交态文案（执行中且按钮不可点，带省略号）。 */
    const val FETCHING_PRICE = "获取价格中…"
    const val PREPARING_PAY = "准备支付中…"
    const val CONTINUING_PAY = "继续支付中…"
}
