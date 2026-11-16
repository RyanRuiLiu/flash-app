package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot

/** 洗衣机订单命令；MUST NOT 做展示用 Flow 缓存。 */
@Suppress("TooManyFunctions")
internal interface PenguinLifeWasherOrderRepository {
    /**
     * 价格测算；`payToken` 非空时（截取模式）支付链会话 token 覆盖本人会话，
     * `promotionsJson` 为显式选中项（重算），缺省空数组（自动选优）。
     */
    suspend fun preview(
        itemsJson: String,
        promotionsJson: String = "[]",
        isAutoSelectPromotion: String = "1",
        forbiddenPromotionsJson: String,
        payToken: String? = null,
    ): Result<PenguinLifeWasherPreview>

    suspend fun fetchPayChannels(
        imei: String,
        goodsId: String,
        payPrice: String,
        orgId: String,
        combineOrderStatus: Boolean,
        payToken: String? = null,
    ): Result<List<PenguinLifeWasherPayChannel>>

    suspend fun fetchAgainPayChannels(
        orderNo: String,
        shopId: String,
        payToken: String? = null,
    ): Result<List<PenguinLifeWasherPayChannel>>

    suspend fun checkDevice(goodsId: String): Result<PenguinLifeWasherHealth>

    suspend fun syncMachine(msgId: String): Result<Boolean>

    suspend fun checkLocation(
        imei: String,
        orgId: String,
    ): Result<Boolean>

    suspend fun createOrder(
        imei: String,
        categoryCode: String,
        lat: String,
        lng: String,
        itemsJson: String,
        promotionsJson: String,
        payToken: String? = null,
    ): Result<PenguinLifeWasherCreatedOrder>

    suspend fun prepay(
        orderNo: String,
        payType: String,
        againFlag: String = "1",
        payToken: String? = null,
    ): Result<PenguinLifeWasherPrePay>

    /** 余额支付（0 元单）；成功以回执 `orderId` 非 "-1" 为准。 */
    suspend fun payWithBalance(
        orderNo: String,
        payToken: String? = null,
    ): Result<Unit>

    suspend fun payStatus(
        orderNo: String,
        payType: String,
        payToken: String? = null,
    ): Result<Boolean>

    suspend fun deviceIsStart(
        orderNo: String,
        payToken: String? = null,
    ): Result<Boolean>

    suspend fun fetchOrderDetail(
        orderId: String,
        payToken: String? = null,
    ): Result<PenguinLifeWasherOrderSnapshot>

    /** `order/list` 第 1 页（状态码 500 查询域）条目；洗衣机卡设备状态查询。 */
    suspend fun fetchWasherStatusOrders(
        pageSize: String,
        displayTag: String,
    ): Result<List<PenguinLifeWasherOrderListItem>>

    suspend fun fetchShopOutline(
        orgId: Long,
        goodsId: String,
    ): Result<PenguinLifeShopOutlineSnapshot>

    suspend fun fetchCombineDetail(
        combineNo: String,
        payToken: String? = null,
    ): Result<PenguinLifeWasherCombineDetail>

    /**
     * `trade/device/find_fault` 故障判定；官方语义以 `ifFault` 判定，返回 `faultDesc` 原文。
     * 订单按所属账号查询：截取模式订单必须传对应池会话 `payToken`，本人单缺省。
     */
    suspend fun fetchFaultSolution(
        orderNo: String,
        payToken: String? = null,
    ): String?
}
