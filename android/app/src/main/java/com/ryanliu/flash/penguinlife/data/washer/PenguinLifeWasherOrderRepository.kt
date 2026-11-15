package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot

/** 洗衣机订单命令；MUST NOT 做展示用 Flow 缓存。 */
@Suppress("TooManyFunctions")
internal interface PenguinLifeWasherOrderRepository {
    suspend fun preview(
        itemsJson: String,
        isAutoSelectPromotion: String,
        forbiddenPromotionsJson: String,
    ): Result<PenguinLifeWasherPreview>

    suspend fun fetchPayChannels(
        imei: String,
        goodsId: String,
        payPrice: String,
        orgId: String,
        combineOrderStatus: Boolean,
    ): Result<List<PenguinLifeWasherPayChannel>>

    suspend fun fetchAgainPayChannels(
        orderNo: String,
        shopId: String,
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
    ): Result<PenguinLifeWasherCreatedOrder>

    suspend fun prepay(
        orderNo: String,
        payType: String = "13",
        againFlag: String = "1",
    ): Result<PenguinLifeWasherPrePay>

    suspend fun payStatus(
        orderNo: String,
        payType: String = "13",
    ): Result<Boolean>

    suspend fun deviceIsStart(orderNo: String): Result<Boolean>

    suspend fun fetchOrderDetail(orderId: String): Result<PenguinLifeWasherOrderSnapshot>

    /** `order/list` 第 1 页（状态码 500 查询域）条目；洗衣机卡设备状态查询。 */
    suspend fun fetchWasherStatusOrders(
        pageSize: String,
        displayTag: String,
    ): Result<List<PenguinLifeWasherOrderListItem>>

    suspend fun fetchShopOutline(
        orgId: Long,
        goodsId: String,
    ): Result<PenguinLifeShopOutlineSnapshot>

    suspend fun fetchCombineDetail(combineNo: String): Result<PenguinLifeWasherCombineDetail>

    suspend fun fetchFaultSolution(orderNo: String): String?

    /** 取消组合单（`trade/combine/cancel`）。 */
    suspend fun cancelCombine(combineNo: String): Result<Unit>
}
