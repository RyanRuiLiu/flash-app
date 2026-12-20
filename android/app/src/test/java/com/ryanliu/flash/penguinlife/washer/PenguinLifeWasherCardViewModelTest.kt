package com.ryanliu.flash.penguinlife.washer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.core.security.PassThroughCipher
import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.data.washer.FakeCatalog
import com.ryanliu.flash.penguinlife.data.washer.FakeDeviceRepository
import com.ryanliu.flash.penguinlife.data.washer.FakeOrderRepository
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderListItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrderEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrderStore
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedStore
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 主页洗衣机卡回归测试：动态格子聚合、订单终结剔除、状态未知与传输失败保留、
 * 会话失效不执行剔除（防误删门）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeWasherCardViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var scannedStore: PenguinLifeWasherScannedStore
    private lateinit var runningOrderStore: PenguinLifeWasherRunningOrderStore
    private lateinit var orderRepository: FakeOrderRepository
    private lateinit var deviceRepository: FakeDeviceRepository
    private lateinit var sessionStore: PenguinLifeLocalSessionStore
    private lateinit var viewModel: PenguinLifeWasherCardViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dataStore =
            PreferenceDataStoreFactory.create(
                scope = kotlinx.coroutines.CoroutineScope(testDispatcher),
                produceFile = { tempFolder.newFile("card_session.preferences_pb") },
            )
        sessionStore =
            PenguinLifeLocalSessionStore(
                dataStore = dataStore,
                sessionHolder = PenguinLifeSessionHolder().apply { markHydrated() },
                secretCipher = PassThroughCipher(),
            )
        scannedStore =
            PenguinLifeWasherScannedStore(
                dataStore =
                    PreferenceDataStoreFactory.create(
                        scope = kotlinx.coroutines.CoroutineScope(testDispatcher),
                        produceFile = { tempFolder.newFile("card_scanned.preferences_pb") },
                    ),
                secretCipher = PassThroughCipher(),
            )
        runningOrderStore =
            PenguinLifeWasherRunningOrderStore(
                dataStore =
                    PreferenceDataStoreFactory.create(
                        scope = kotlinx.coroutines.CoroutineScope(testDispatcher),
                        produceFile = { tempFolder.newFile("card_running_order.preferences_pb") },
                    ),
                secretCipher = PassThroughCipher(),
            )
        orderRepository = FakeOrderRepository()
        deviceRepository = FakeDeviceRepository()
        viewModel =
            PenguinLifeWasherCardViewModel(
                deviceRepository = deviceRepository,
                orderRepository = orderRepository,
                sessionStore = sessionStore,
                runningOrderStore = runningOrderStore,
                scannedStore = scannedStore,
                networkWatcher = NetworkWatcher(context),
            )
        // 未登录的空会话即当前态；避免构造期刷新与用例刷新相互排队。
        runTest { advanceUntilIdle() }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun registerScanned(orderId: String = "order-scan") {
        scannedStore.register(
            PenguinLifeWasherScannedEntry(
                goodsId = SCANNED_GOODS_ID,
                name = "洗衣机",
                orderId = orderId,
                payToken = null,
                createdAt = 1L,
            ),
        )
    }

    private fun kotlinx.coroutines.test.TestScope.advanceAndAssertCard(vararg goodsIds: String) {
        advanceUntilIdle()
        val state = viewModel.cardState.value
        assertEquals(goodsIds.toList(), state.devices.map { it.goodsId })
    }

    @Test
    fun refresh_mergesPresetAndScannedDevices() =
        runTest {
            registerScanned()
            viewModel.refreshOnEntry()
            advanceAndAssertCard(
                "1101169505",
                "1101169506",
                "1101169507",
                SCANNED_GOODS_ID,
            )
            assertEquals(4, viewModel.cardState.value.entries.size)
        }

    @Test
    fun prune_finishedOrderRemovesScanned() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            advanceUntilIdle()
            registerScanned()
            orderRepository.orderDetailStatus = 3
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            assertTrue(scannedStore.entries.first().isEmpty())
        }

    @Test
    fun prune_unknownStatusKeepsScanned() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            registerScanned()
            orderRepository.orderDetailStatus = null
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            assertEquals(1, scannedStore.entries.first().size)
        }

    @Test
    fun prune_transportFailureKeepsScanned() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            registerScanned()
            orderRepository.failDetail = true
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            assertEquals(1, scannedStore.entries.first().size)
        }

    @Test
    fun prune_skippedWhenOrderListFails() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            advanceUntilIdle()
            registerScanned()
            orderRepository.failStatusOrders = true
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            // order/list 失败（本人会话不可信）：剔除步骤不执行，登记保留。
            assertEquals(1, scannedStore.entries.first().size)
        }

    @Test
    fun refresh_deviceTransportFailure_retriesWholeCard() =
        runTest {
            deviceRepository.washerDeviceCalls = 0
            deviceRepository.washerDeviceFailure = IOException("断网")
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            // 三台预设设备 × 三次尝试：传输失败计入整体失败并由执行器重试。
            assertEquals(9, deviceRepository.washerDeviceCalls)
            val state = viewModel.cardState.value
            assertEquals(3, state.entries.size)
            assertTrue(state.entries.values.all { entry -> entry == null })
        }

    @Test
    fun refresh_deviceBusinessFailure_doesNotRetry() =
        runTest {
            deviceRepository.washerDeviceCalls = 0
            deviceRepository.washerDeviceFailure =
                PenguinLifeError.Business(code = 200, message = "设备停用")
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            // 业务失败只落空值，不触发整卡重试。
            assertEquals(3, deviceRepository.washerDeviceCalls)
            val state = viewModel.cardState.value
            assertEquals(3, state.entries.size)
            assertTrue(state.entries.values.all { entry -> entry == null })
        }

    @Test
    fun prune_refundingOrderKeepsScanned() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            registerScanned()
            orderRepository.orderDetailStatus = 4
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            assertEquals(1, scannedStore.entries.first().size)
        }

    @Test
    fun externalOrder_unknownDevice_addsEphemeralColumn() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            orderRepository.statusOrders =
                listOf(runningListItem(goodsId = "9999", orderId = "external-unknown"))
            orderRepository.orderDetailCompleteTime = "2026-12-20 23:30:00"
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            val state = viewModel.cardState.value
            val device = state.devices.lastOrNull()
            assertEquals("9999", device?.goodsId)
            assertEquals(PenguinLifeWasherDevices.FALLBACK_NAME, device?.name)
            assertNotNull(state.runningOrders["9999"]?.completeTimeEpochMs)
        }

    @Test
    fun externalOrder_showsCountdownFromListAndDetail() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            orderRepository.statusOrders =
                listOf(runningListItem(goodsId = FakeCatalog.GOODS_ID, orderId = "external-1"))
            orderRepository.orderDetailCompleteTime = "2026-12-20 23:30:00"
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            val running = viewModel.cardState.value.runningOrders[FakeCatalog.GOODS_ID]
            assertNotNull(running)
            assertEquals("external-1", running?.orderId)
            assertNotNull(running?.completeTimeEpochMs)
        }

    @Test
    fun externalOrder_detailFailureUsesListCompleteTime() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            orderRepository.statusOrders =
                listOf(
                    runningListItem(
                        goodsId = FakeCatalog.GOODS_ID,
                        orderId = "external-2",
                        completeTime = "2026-12-20 23:30:00",
                    ),
                )
            orderRepository.failDetail = true
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            val running = viewModel.cardState.value.runningOrders[FakeCatalog.GOODS_ID]
            assertNotNull(running?.completeTimeEpochMs)
        }

    @Test
    fun registeredOrder_pendingStatusKeepsRegistrationUntilTerminal() =
        runTest {
            sessionStore.saveSession(PenguinLifeSession(token = "tk", phone = "138"))
            advanceUntilIdle()
            runningOrderStore.register(
                PenguinLifeWasherRunningOrderEntry(
                    orderId = "reg-1",
                    goodsId = FakeCatalog.GOODS_ID,
                    payToken = null,
                    createdAt = 1L,
                ),
            )
            orderRepository.orderDetailStatus = 0
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            assertTrue(runningOrderStore.entries.first().any { entry -> entry.orderId == "reg-1" })

            orderRepository.orderDetailStatus = 3
            viewModel.refreshOnEntry()
            advanceUntilIdle()
            assertTrue(runningOrderStore.entries.first().isEmpty())
        }

    private fun runningListItem(
        goodsId: String,
        orderId: String,
        completeTime: String? = null,
    ): PenguinLifeWasherOrderListItem {
        val fields = mutableMapOf<String, String?>("id" to orderId, "orderStatus" to "2")
        if (completeTime != null) {
            fields["completeTime"] = completeTime
        }
        return PenguinLifeWasherOrderListItem(
            fields = fields,
            tradeOrderItems = listOf(mapOf("goodsId" to goodsId)),
        )
    }

    private companion object {
        const val SCANNED_GOODS_ID = "1101177777"
    }
}
