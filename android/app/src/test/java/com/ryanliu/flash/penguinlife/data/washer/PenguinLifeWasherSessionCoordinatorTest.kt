package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ryanliu.flash.core.security.PassThroughCipher
import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeGoodsDetailSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeGoodsSkuSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeScanV2Result
import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentGateway
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentResult
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 洗衣机测价链回归测试：截取会话登录态被拒时作废 token 重领一次后重测（死循环防线）。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class PenguinLifeWasherSessionCoordinatorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeDeviceRepository : PenguinLifeDeviceRepository {
        override suspend fun fetchGoodsDetail(
            goodsId: String,
        ): Result<PenguinLifeGoodsDetailSnapshot> = Result.failure(IllegalStateException("未触达"))

        override suspend fun fetchScanV2(
            idTypeKey: String,
            idValue: String,
        ): Result<PenguinLifeScanV2Result> = Result.failure(IllegalStateException("未触达"))

        override suspend fun fetchWasherDevice(goodsId: String): Result<PenguinLifeWasherDevice> =
            Result.success(fakeDevice())

        override suspend fun fetchWasherSkus(goodsId: String): Result<List<PenguinLifeWasherSku>> =
            Result.success(listOf(fakeSku()))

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

    private class FakeOrderRepository : PenguinLifeWasherOrderRepository {
        var previewCalls = 0
        var firstPreviewFails = true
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
            return if (previewCalls == 1 && firstPreviewFails) {
                Result.failure(PenguinLifeError.NotLoggedIn("登录已失效"))
            } else {
                Result.success(
                    PenguinLifeWasherPreview(
                        tradeType = 1,
                        originPrice = null,
                        discountPrice = null,
                        realPrice = "3.00",
                        items = emptyList(),
                        promotionsJson = null,
                    ),
                )
            }
        }

        override suspend fun fetchPayChannels(
            imei: String,
            goodsId: String,
            payPrice: String,
            orgId: String,
            combineOrderStatus: Boolean,
            payToken: String?,
        ): Result<List<PenguinLifeWasherPayChannel>> =
            Result.success(
                listOf(
                    PenguinLifeWasherPayChannel(
                        method = 13,
                        methodName = "支付宝",
                        defaultFlag = true,
                        useStatus = true,
                        sort = 1,
                    ),
                ),
            )

        override suspend fun fetchAgainPayChannels(
            orderNo: String,
            shopId: String,
            payToken: String?,
        ): Result<List<PenguinLifeWasherPayChannel>> = Result.success(emptyList())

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
        ): Result<PenguinLifeWasherCreatedOrder> =
            Result.success(
                PenguinLifeWasherCreatedOrder(
                    tradeType = 1,
                    tradeNo = "trade-1",
                    orderId = "order-1",
                    combineNo = null,
                    subOrders = emptyList(),
                ),
            )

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
        ): Result<PenguinLifeWasherOrderSnapshot> =
            Result.success(
                PenguinLifeWasherOrderSnapshot(
                    orderNo = "order-1",
                    orderId = "order-1",
                    orderType = null,
                    orderStatus = 2,
                    completeTime = null,
                    machineFunctionName = "标准洗",
                    markMinutes = 30,
                    payPrice = "3.00",
                    itemCategories = emptyList(),
                ),
            )

        override suspend fun fetchWasherStatusOrders(
            pageSize: String,
            displayTag: String,
        ): Result<List<PenguinLifeWasherOrderListItem>> = Result.success(emptyList())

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

    private class FakePaymentGateway : PenguinLifeWasherPaymentGateway {
        override suspend fun pay(
            activity: android.app.Activity?,
            orderInfo: String,
        ): PenguinLifeWasherPaymentResult = PenguinLifeWasherPaymentResult.Success
    }

    private class FakeLastSkuStore : PenguinLifeWasherLastSkuStore {
        val stored = MutableStateFlow<String?>(null)

        override val lastSkuName: Flow<String?> = stored

        override suspend fun store(skuName: String) {
            stored.value = skuName
        }
    }

    private class FakePayTokenProvider : WasherPayTokenProvider {
        var enabled = true
        var acquisitions = 0

        override fun isInterceptionEnabled(): Boolean = enabled

        override suspend fun acquirePayToken(
            goodsId: String,
            imei: String?,
            orgId: String?,
            deviceName: String?,
        ): Result<String> {
            acquisitions += 1
            return Result.success("token-$acquisitions")
        }
    }

    private fun TestScope.buildCoordinator(
        provider: FakePayTokenProvider,
        orderRepository: FakeOrderRepository,
    ): PenguinLifeWasherSessionCoordinator =
        PenguinLifeWasherSessionCoordinator(
            scope = CoroutineScope(coroutineContext),
            deviceRepository = FakeDeviceRepository(),
            orderRepository = orderRepository,
            paymentGateway = FakePaymentGateway(),
            lastSkuStore = FakeLastSkuStore(),
            payTokenProvider = provider,
            interceptionStore =
                PenguinLifeWasherInterceptionStore(
                    dataStore =
                        PreferenceDataStoreFactory.create(
                            produceFile = { tempFolder.newFile("coord_test.preferences_pb") },
                        ),
                    secretCipher = PassThroughCipher(),
                ),
        )

    @Test
    fun interception_previewRejected_reissuesTokenAndReprices() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository()
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            // 首测 401 后重领 token-2 再测成功：token/价格均按新会话贯穿。
            assertEquals(2, provider.acquisitions)
            assertEquals(
                listOf<String?>("token-1", "token-2", "token-2"),
                orderRepository.previewTokens,
            )
            assertEquals("token-2", state.session.payToken)
            assertEquals("3.00", state.session.preview?.realPrice)
            assertTrue(!state.priceLoading)
        }

    @Test
    fun nativeMode_previewsWithoutPayToken() =
        runTest {
            val provider = FakePayTokenProvider().apply { enabled = false }
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(0, provider.acquisitions)
            assertEquals(listOf<String?>(null), orderRepository.previewTokens)
            assertNull(state.session.payToken)
            assertEquals("3.00", state.session.preview?.realPrice)
        }

    private companion object {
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
    }
}
