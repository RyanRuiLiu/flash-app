package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ryanliu.flash.core.security.PassThroughCipher
import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.core.washerpay.WasherPayTokenSource
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeGoodsDetailSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeGoodsSkuSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeScanV2Result
import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentGateway
import com.ryanliu.flash.penguinlife.payment.PenguinLifeWasherPaymentResult
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

        /** 全部领取失败（比价全失败场景）。 */
        var failAll = false

        /** 指定第 N 次领取失败（单候选失败隔离）。 */
        var failAt: Set<Int> = emptySet()

        /** 第 N 次领取挂起，用于模拟候选进行中的点击/离页。 */
        var gateAt: Int? = null
        var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

        override fun isInterceptionEnabled(): Boolean = enabled

        override suspend fun prepareTokenSource(
            goodsId: String,
            imei: String?,
            orgId: String?,
            deviceName: String?,
        ): Result<WasherPayTokenSource> =
            Result.success(
                WasherPayTokenSource {
                    acquisitions += 1
                    if (failAll || acquisitions in failAt) {
                        Result.failure(IllegalStateException("失败"))
                    } else {
                        if (acquisitions == gateAt) {
                            gate?.await()
                        }
                        Result.success("token-$acquisitions")
                    }
                },
            )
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
            runningOrderStore = buildRunningOrderStore(CoroutineScope(coroutineContext)),
        )

    private fun buildRunningOrderStore(
        scope: CoroutineScope = CoroutineScope(Dispatchers.IO),
    ): PenguinLifeWasherRunningOrderStore =
        PenguinLifeWasherRunningOrderStore(
            dataStore =
                PreferenceDataStoreFactory.create(
                    scope = scope,
                    produceFile = { tempFolder.newFile("coord_test.preferences_pb") },
                ),
            secretCipher = PassThroughCipher(),
        )

    private suspend fun PenguinLifeWasherSessionCoordinator.runningOrderIds(): List<String> =
        runningOrderStore.entries.first().map { entry -> entry.orderId }

    @Test
    fun interception_previewRejected_reissuesTokenAndReprices() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository()
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            // 首测 401 后重领 token-2：该候选重测与二次重选均用新 token；其余 4 个候选照常串行。
            assertEquals(6, provider.acquisitions)
            assertEquals(
                listOf<String?>("token-1", "token-2", "token-2"),
                orderRepository.previewTokens.take(3),
            )
            assertEquals(7, orderRepository.previewCalls)
            assertEquals("token-2", state.session.payToken)
            assertEquals("3.00", state.session.preview?.realPrice)
            assertTrue(!state.compareRunning)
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
                    runningOrderStore = buildRunningOrderStore(),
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
            // 建单成功即登记运行订单（建单时点），支付链完成不影响登记。
            assertEquals(listOf("order-1"), coordinator.runningOrderIds())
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
            assertEquals(5, provider.acquisitions)
            assertEquals("3.00", state.session.preview?.realPrice)
        }

    @Test
    fun search_keepsLowestPriceAcrossAccounts() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository =
                FakeOrderRepository().apply {
                    firstPreviewFails = false
                    pricesByToken =
                        mapOf(
                            "token-1" to "2.77",
                            "token-2" to "2.39",
                            "token-3" to "2.77",
                        )
                }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(5, provider.acquisitions)
            assertEquals("token-2", state.session.payToken)
            assertEquals("2.39", state.session.preview?.realPrice)
            assertTrue(!state.compareRunning)
            assertTrue(!state.priceLoading)
        }

    @Test
    fun search_skipsFailedCandidatesAndKeepsSearching() =
        runTest {
            val provider = FakePayTokenProvider().apply { failAt = setOf(2) }
            val orderRepository =
                FakeOrderRepository().apply {
                    firstPreviewFails = false
                    failPreviewTokens = setOf("token-4")
                    pricesByToken =
                        mapOf(
                            "token-1" to "2.77",
                            "token-3" to "2.39",
                        )
                }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            // 第 2 次领取失败、第 4 个候选测价失败，均只跳过该候选，后续候选继续比价。
            assertEquals(5, provider.acquisitions)
            assertEquals("token-3", state.session.payToken)
            assertEquals("2.39", state.session.preview?.realPrice)
            assertTrue(!state.compareRunning)
        }

    @Test
    fun confirmWithBest_marksSubmittingBeforePaymentJobRuns() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            coordinator.confirmAndPay(activity = null)

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(PenguinLifeWasherSessionCopy.PREPARING_PAY, state.submittingLabel)
            advanceUntilIdle()
        }

    @Test
    fun retryPrice_marksFetchingPriceBeforeStart() =
        runTest {
            val provider = FakePayTokenProvider().apply { failAll = true }
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()
            assertTrue(
                (coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku).priceFailed,
            )

            coordinator.retryPrice()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(PenguinLifeWasherSessionCopy.FETCHING_PRICE, state.submittingLabel)
            advanceUntilIdle()
        }

    @Test
    fun retryPrice_pricesWithoutCreatingOrder() =
        runTest {
            val provider = FakePayTokenProvider().apply { failAll = true }
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            provider.failAll = false
            coordinator.retryPrice()
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals("3.00", state.session.preview?.realPrice)
            assertTrue(!state.priceFailed)
            assertNull(state.submittingLabel)
            assertEquals(0, orderRepository.createCalls)
        }

    @Test
    fun retryPrice_failureKeepsRetryState() =
        runTest {
            val provider = FakePayTokenProvider().apply { failAll = true }
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            coordinator.retryPrice()
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertTrue(state.priceFailed)
            assertNull(state.submittingLabel)
            assertTrue(!state.errorMessage.isNullOrBlank())
            assertEquals(0, orderRepository.createCalls)
        }

    @Test
    fun confirmDuringSearch_freezesBestAndStopsRemainingCandidates() =
        runTest {
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val provider =
                FakePayTokenProvider().apply {
                    gateAt = 3
                    this.gate = gate
                }
            val orderRepository =
                FakeOrderRepository().apply {
                    firstPreviewFails = false
                    pricesByToken =
                        mapOf(
                            "token-1" to "2.77",
                            "token-2" to "2.39",
                        )
                }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val comparing = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertTrue(comparing.compareRunning)
            assertEquals("token-2", comparing.session.payToken)

            coordinator.confirmAndPay(activity = null)
            advanceUntilIdle()

            assertEquals(1, orderRepository.createCalls)
            assertEquals(3, provider.acquisitions)
            // 候选 1、2 各 auto+manual 两次；候选 3 未完成测价。
            assertEquals(4, orderRepository.previewCalls)
        }

    @Test
    fun confirmWithBest_usesNoExtraPriceRequests() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository =
                FakeOrderRepository().apply {
                    firstPreviewFails = false
                    pricesByToken = mapOf("token-2" to "2.39")
                }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()
            val acquisitions = provider.acquisitions
            val previewCalls = orderRepository.previewCalls

            coordinator.confirmAndPay(activity = null)
            advanceUntilIdle()

            assertEquals(1, orderRepository.createCalls)
            assertEquals(acquisitions, provider.acquisitions)
            assertEquals(previewCalls, orderRepository.previewCalls)
        }

    @Test
    fun selectSkuKeepsBestAccountWithoutNewAcquisition() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository =
                FakeOrderRepository().apply {
                    firstPreviewFails = false
                    pricesByToken = mapOf("token-2" to "2.39")
                }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()
            val acquisitions = provider.acquisitions

            coordinator.selectSku(FakeCatalog.fakeSku2().skuId)
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(acquisitions, provider.acquisitions)
            assertEquals("token-2", state.session.payToken)
            assertEquals("2.39", state.session.preview?.realPrice)
            assertEquals("token-2", orderRepository.previewTokens.last())
        }

    @Test
    fun selectSameSku_isNoOp() =
        runTest {
            val provider = FakePayTokenProvider()
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()
            val acquisitions = provider.acquisitions
            val previewCalls = orderRepository.previewCalls

            coordinator.selectSku(FakeCatalog.fakeSku().skuId)
            advanceUntilIdle()

            assertEquals(acquisitions, provider.acquisitions)
            assertEquals(previewCalls, orderRepository.previewCalls)
            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(FakeCatalog.fakeSku().skuId, state.session.selectedSkuId)
        }

    @Test
    fun cancelPriceJob_stopsBackgroundSearch() =
        runTest {
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            val provider =
                FakePayTokenProvider().apply {
                    gateAt = 3
                    this.gate = gate
                }
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            coordinator.cancelPriceJob()
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(3, provider.acquisitions)
            assertTrue(!state.compareRunning)
            assertTrue(!state.priceLoading)
        }

    @Test
    fun searchAllAccountsFail_keepsEstimateWithoutError() =
        runTest {
            val provider = FakePayTokenProvider().apply { failAll = true }
            val orderRepository = FakeOrderRepository().apply { firstPreviewFails = false }
            val coordinator = buildCoordinator(provider, orderRepository)
            coordinator.start(GOODS_ID, imei = "", deviceName = "4号-左")
            advanceUntilIdle()

            val state = coordinator.state.value as PenguinLifeWasherSessionState.SelectingSku
            assertEquals(5, provider.acquisitions)
            assertNull(state.session.preview)
            assertTrue(!state.compareRunning)
            assertTrue(!state.priceLoading)
            assertNull(state.errorMessage)
            assertTrue(state.priceFailed)
        }

    private companion object {
        const val GOODS_ID = FakeCatalog.GOODS_ID
    }
}
