package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeGoodsDetailSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeGoodsSkuSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeScanV2Result
import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError

/** 设备域仓库假实现：洗衣机目录固定（details 即用即返回），其余未触达即失败。 */
internal class FakeDeviceRepository : PenguinLifeDeviceRepository {
    /** 非空时设备短状态按该错误失败；用于校验传输/业务失败的刷新语义。 */
    var washerDeviceFailure: Throwable? = null
    var washerDeviceCalls = 0

    override suspend fun fetchGoodsDetail(goodsId: String): Result<PenguinLifeGoodsDetailSnapshot> =
        Result.failure(IllegalStateException("未触达"))

    override suspend fun fetchScanV2(
        idTypeKey: String,
        idValue: String,
    ): Result<PenguinLifeScanV2Result> = Result.failure(IllegalStateException("未触达"))

    override suspend fun fetchWasherDevice(goodsId: String): Result<PenguinLifeWasherDevice> {
        washerDeviceCalls += 1
        return washerDeviceFailure?.let { error -> Result.failure(error) }
            ?: Result.success(FakeCatalog.fakeDevice())
    }

    override suspend fun fetchWasherSkus(goodsId: String): Result<List<PenguinLifeWasherSku>> =
        Result.success(listOf(FakeCatalog.fakeSku(), FakeCatalog.fakeSku2()))

    override suspend fun fetchWasherAttachItems(
        goodsId: String,
    ): Result<List<PenguinLifeWasherAttachItem>> = Result.success(emptyList())

    override suspend fun fetchWaterSku(goodsId: String): Result<PenguinLifeGoodsSkuSnapshot> =
        Result.failure(IllegalStateException("未触达"))

    override suspend fun fetchShopOutline(
        orgId: Long,
        goodsId: String,
    ): Result<PenguinLifeShopOutlineSnapshot> =
        Result.success(PenguinLifeShopOutlineSnapshot(lat = 31.0, lng = 120.0))

    override suspend fun checkUserIsRisk(): Result<Boolean> = Result.success(false)

    override suspend fun isCheckLocation(
        imei: String,
        orgId: Long,
    ): Result<Boolean> = Result.success(false)

    override suspend fun fetchAfterPayChannels(
        imei: String,
        orgId: Long,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun addAfterPayChannel(method: Int): Result<Unit> = Result.success(Unit)
}

/** 订单/支付仓库假实现：preview 序列与订单状态可编程，渠道固定余额+支付宝。 */
internal class FakeOrderRepository : PenguinLifeWasherOrderRepository {
    var previewCalls = 0
    var firstPreviewFails = true
    var realPrice = "3.00"

    /** 按池会话 token 返回不同净价；未配置的 token 回落 [realPrice]。 */
    var pricesByToken: Map<String, String> = emptyMap()

    /** 指定 token 的测价返回传输失败，用于候选失败隔离。 */
    var failPreviewTokens: Set<String> = emptySet()
    var orderDetailStatus: Int? = 2
    var orderDetailCompleteTime: String? = null
    var statusOrders: List<PenguinLifeWasherOrderListItem> = emptyList()
    var failDetail = false
    var failStatusOrders = false
    var orderDetailCalls = 0
    var createCalls = 0
    val previewTokens = mutableListOf<String?>()

    override suspend fun preview(
        itemsJson: String,
        promotionsJson: String,
        isAutoSelectPromotion: String,
        forbiddenPromotionsJson: String,
        payToken: String?,
    ): Result<PenguinLifeWasherPreview> {
        previewCalls += 1
        previewTokens += payToken
        return when {
            previewCalls == 1 && firstPreviewFails -> {
                Result.failure(PenguinLifeError.NotLoggedIn("登录已失效"))
            }

            payToken in failPreviewTokens -> {
                Result.failure(java.io.IOException("断"))
            }

            else -> {
                Result.success(
                    PenguinLifeWasherPreview(
                        tradeType = 1,
                        originPrice = null,
                        discountPrice = null,
                        realPrice = payToken?.let { pricesByToken[it] } ?: realPrice,
                        items = emptyList(),
                        promotionsJson = null,
                    ),
                )
            }
        }
    }

    override suspend fun fetchPayChannels(
        imei: String,
        goodsId: String,
        payPrice: String,
        orgId: String,
        combineOrderStatus: Boolean,
        payToken: String?,
    ): Result<List<PenguinLifeWasherPayChannel>> = Result.success(FakeCatalog.allChannels())

    override suspend fun fetchAgainPayChannels(
        orderNo: String,
        shopId: String,
        payToken: String?,
    ): Result<List<PenguinLifeWasherPayChannel>> = Result.success(FakeCatalog.allChannels())

    override suspend fun checkDevice(goodsId: String): Result<PenguinLifeWasherHealth> =
        Result.success(PenguinLifeWasherHealth(msgId = null, health = true, faultDesc = null))

    override suspend fun syncMachine(msgId: String): Result<Boolean> = Result.success(true)

    override suspend fun checkLocation(
        imei: String,
        orgId: String,
    ): Result<Boolean> = Result.success(false)

    override suspend fun createOrder(
        imei: String,
        categoryCode: String,
        lat: String,
        lng: String,
        itemsJson: String,
        promotionsJson: String,
        payToken: String?,
    ): Result<PenguinLifeWasherCreatedOrder> {
        createCalls += 1
        return Result.success(
            PenguinLifeWasherCreatedOrder(
                tradeType = 1,
                tradeNo = "trade-1",
                orderId = "order-1",
                combineNo = null,
                subOrders = emptyList(),
            ),
        )
    }

    override suspend fun prepay(
        orderNo: String,
        payType: String,
        againFlag: String,
        payToken: String?,
    ): Result<PenguinLifeWasherPrePay> =
        Result.success(
            PenguinLifeWasherPrePay(
                exist = true,
                prepayParam = "param",
                payTypeList = null,
                payNo = null,
                gateway = null,
            ),
        )

    override suspend fun payWithBalance(
        orderNo: String,
        payToken: String?,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun payStatus(
        orderNo: String,
        payType: String,
        payToken: String?,
    ): Result<Boolean> = Result.success(true)

    override suspend fun deviceIsStart(
        orderNo: String,
        payToken: String?,
    ): Result<Boolean> = Result.success(true)

    override suspend fun fetchOrderDetail(
        orderId: String,
        payToken: String?,
    ): Result<PenguinLifeWasherOrderSnapshot> {
        orderDetailCalls += 1
        if (failDetail) {
            return Result.failure(java.io.IOException("断"))
        }
        return Result.success(
            PenguinLifeWasherOrderSnapshot(
                orderNo = orderId,
                orderId = orderId,
                orderType = null,
                orderStatus = orderDetailStatus,
                completeTime = orderDetailCompleteTime,
                machineFunctionName = "标准洗",
                markMinutes = 30,
                payPrice = "3.00",
                itemCategories = emptyList(),
            ),
        )
    }

    override suspend fun fetchWasherStatusOrders(
        pageSize: String,
        displayTag: String,
    ): Result<List<PenguinLifeWasherOrderListItem>> =
        if (failStatusOrders) {
            Result.failure(java.io.IOException("断"))
        } else {
            Result.success(statusOrders)
        }

    override suspend fun fetchShopOutline(
        orgId: Long,
        goodsId: String,
    ): Result<PenguinLifeShopOutlineSnapshot> = Result.failure(IllegalStateException("未触达"))

    override suspend fun fetchCombineDetail(
        combineNo: String,
        payToken: String?,
    ): Result<PenguinLifeWasherCombineDetail> = Result.failure(IllegalStateException("未触达"))

    override suspend fun fetchFaultSolution(
        orderNo: String,
        payToken: String?,
    ): String? = null
}

/** 测试目录常量：与生产预设同段的洗衣机目录与 SKU。 */
internal object FakeCatalog {
    const val GOODS_ID = "1101169505"

    fun fakeDevice(): PenguinLifeWasherDevice =
        PenguinLifeWasherDevice(
            goodsId = GOODS_ID,
            name = "南通大学4号机",
            categoryCode = "00",
            imei = "imei-1",
            orgId = "100",
            shopId = "shop-1",
            machineId = null,
            payment = "after",
            tradeMain = 1,
            payTypes = listOf(13),
            deviceErrorCode = null,
            deviceErrorMsg = null,
            announcementContent = null,
        )

    fun fakeSku(): PenguinLifeWasherSku =
        PenguinLifeWasherSku(
            skuId = "9001",
            name = "标准洗",
            feature = null,
            price = "4.00",
            discountPrice = "3.00",
            vipDiscountPrice = null,
            unit = "40",
            attach = 0,
            defaultModel = true,
            scanAvailable = true,
            stockState = null,
            extAttrJson = null,
        )

    fun fakeSku2(): PenguinLifeWasherSku =
        PenguinLifeWasherSku(
            skuId = "9002",
            name = "快速洗",
            feature = null,
            price = "2.00",
            discountPrice = "2.00",
            vipDiscountPrice = null,
            unit = "20",
            attach = 0,
            defaultModel = false,
            scanAvailable = true,
            stockState = null,
            extAttrJson = null,
        )

    fun allChannels(): List<PenguinLifeWasherPayChannel> =
        listOf(
            PenguinLifeWasherPayChannel(
                method = 2,
                methodName = "余额",
                defaultFlag = false,
                useStatus = true,
                sort = 2,
            ),
            PenguinLifeWasherPayChannel(
                method = 13,
                methodName = "支付宝",
                defaultFlag = true,
                useStatus = true,
                sort = 1,
            ),
        )
}
