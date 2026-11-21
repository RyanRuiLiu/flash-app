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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
 * 洗衣机测价/支付链回归测试：截取会话 401 重领重测贯穿、0 元单余额分流、确认下单全链到运行态。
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
        var realPrice = "3.00"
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
                        realPrice = realPrice,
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
        ): Result<List<PenguinLifeWasherPayChannel>> = Result.success(allChannels())

        override suspend fun fetchAgainPayChannels(
            orderNo: String,
            shopId: String,
            payToken: String?,
        ): Result<List<PenguinLifeWasherPayChannel>> = Result.success(allChannels())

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
        var payCalls = 0

        override suspend fun pay(
            activity: android.app.Activity?,
            orderInfo: String,
        ): PenguinLifeWasherPaymentResult {
            payCalls += 1
            return PenguinLifeWasherPaymentResult.Success
        }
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
        gateway: FakePaymentGateway = FakePaymentGateway(),
    ): PenguinLifeWasherSessionCoordinator =
        PenguinLifeWasherSessionCoordinator(
            scope = CoroutineScope(coroutineContext),
            deviceRepository = FakeDeviceRepository(),
            orderRepository = orderRepository,
            paymentGateway = gateway,
            lastSkuStore = FakeLastSkuStore(),
            payTokenProvider = provider,
            interceptionStore = buildInterceptionStore(),
        )

    private fun buildInterceptionStore(): PenguinLifeWasherInterceptionStore =
        PenguinLifeWasherInterceptionStore(
            dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("coord_test.preferences_pb") },
                ),
            secretCipher = PassThroughCipher(),
        )

    private suspend fun PenguinLifeWasherSessionCoordinator.interceptionOrderIds(): List<String> =
        interceptionStore.entries.first().map { entry -> entry.orderId }

    @Test
    fun interception_previewRejected_reissuesTokenAndReprices() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository()
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            // 首测 401 后重领 token-2：重测与二次重选（显式优惠）均用新 token。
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

    @Test
    fun confirm_zeroPriceRoutesBalanceWithoutGateway() =
        runTest {
            val provider = FakePayTokenProvider().apply { enabled = false }
            val orderRepository =
                FakeOrderRepository().apply {
                    firstPreviewFails = false
                    realPrice = "0.00"
                }
            val gateway = FakePaymentGateway()
            val coordinator = buildCoordinator(provider, orderRepository, gateway)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()
            coordinator.confirmAndPay(activity = null)
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.Running
            // 0 元单走余额支付：不拉起第三方支付。
            assertEquals(0, gateway.payCalls)
            assertEquals("order-1", state.session.detailOrderId)
        }

    @Test
    fun confirm_fullChainReachesRunningAndRegisters() {
        // 全链含真实 DataStore 落盘：用真实时间轮询（虚拟时间与 DataStore 的 IO 调度不兼容）。
        kotlinx.coroutines.runBlocking {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository()
            val gateway = FakePaymentGateway()
            val coordinator =
                PenguinLifeWasherSessionCoordinator(
                    scope = CoroutineScope(kotlinx.coroutines.Dispatchers.IO),
                    deviceRepository = FakeDeviceRepository(),
                    orderRepository = orderRepository,
                    paymentGateway = gateway,
                    lastSkuStore = FakeLastSkuStore(),
                    payTokenProvider = provider,
                    interceptionStore = buildInterceptionStore(),
                )
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.delay(500) }
            // 测价就绪后确认下单：全链走真实 DataStore 登记与支付分流。
            coordinator.confirmAndPay(activity = null)
            var lastState: PenguinLifeWasherSessionState? = null
            try {
                kotlinx.coroutines.withTimeout(20_000) {
                    while (coordinator.state.value !is PenguinLifeWasherSessionState.Running) {
                        lastState = coordinator.state.value
                        kotlinx.coroutines.delay(50)
                    }
                }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                val selecting = lastState as? PenguinLifeWasherSessionState.SelectingSku
                org.junit.Assert.fail(
                    "停在 ${lastState?.let { it::class.simpleName }} " +
                        "err=${selecting?.errorMessage} " +
                        "previewCalls=${orderRepository.previewCalls} " +
                        "acquisitions=${provider.acquisitions} " +
                        "payToken=${selecting?.session?.payToken} " +
                        "priceLoading=${selecting?.priceLoading} ($e)",
                )
            }
            val state = coordinator.state.value as PenguinLifeWasherSessionState.Running
            assertEquals("order-1", state.session.detailOrderId)
            assertEquals(1, gateway.payCalls)
            // 建单成功即登记截取单（建单时点），支付链完成不影响登记。
            assertEquals(listOf("order-1"), coordinator.interceptionOrderIds())
        }
    }

    @Test
    fun interceptionToggleAfterStart_rebuildsSessionOnConfirm() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()
            // 页面停留期间关闭截取开关后确认：旧 token/价格/未支付单全部作废，
            // 按原生模式全新贯穿（不再领取池 token）。
            provider.enabled = false
            coordinator.confirmAndPay(activity = null)
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.Running
            assertNull(state.session.payToken)
            assertEquals(1, provider.acquisitions)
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
}
