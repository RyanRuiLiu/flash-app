package com.ryanliu.flash.penguinlife.washer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkWatcher
import com.ryanliu.flash.core.network.RefreshAttemptResult
import com.ryanliu.flash.core.network.RefreshExecutor
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.penguinLifeBusinessMessageOrNull
import com.ryanliu.flash.penguinlife.data.toWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderRepository
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderSnapshot
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderStatus
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrder
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrderEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrderStore
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedStore
import com.ryanliu.flash.penguinlife.data.washer.toWasherRunningOrder
import com.ryanliu.flash.penguinlife.data.washer.withFaultText
import com.ryanliu.flash.penguinlife.data.washer.withServerCompleteTime
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherCardViewModel")

/** 首页洗衣机卡 UI 状态（metric 行数据源）。 */
internal data class PenguinLifeWasherCardUiState(
    val isLoading: Boolean = true,
    val isLoggedIn: Boolean = false,
    val isSessionHydrated: Boolean = false,
    /** 格子清单：预设机在前，扫码添加的动态机居中，仅由账号运行单发现的机台在后。 */
    val devices: List<PenguinLifeWasherPreset> = emptyList(),
    val entries: Map<String, PenguinLifeWasherStatusEntry?> = emptyMap(),
    val runningOrders: Map<String, PenguinLifeWasherRunningOrder> = emptyMap(),
)

/** 首页洗衣机卡状态源：预设机与扫码添加的动态机 + 设备短状态 + 当前用户运行中订单。 */
@Suppress("TooManyFunctions")
@HiltViewModel
internal class PenguinLifeWasherCardViewModel
    @Inject
    constructor(
        private val deviceRepository: PenguinLifeDeviceRepository,
        private val orderRepository: PenguinLifeWasherOrderRepository,
        private val sessionStore: PenguinLifeLocalSessionStore,
        private val runningOrderStore: PenguinLifeWasherRunningOrderStore,
        private val scannedStore: PenguinLifeWasherScannedStore,
        networkWatcher: NetworkWatcher,
    ) : ViewModel() {
        /** 预设设备清单（开发期配置）。 */
        private val presetDevices: List<PenguinLifeWasherPreset> = PenguinLifeWasherDevices.ALL

        private val entries =
            MutableStateFlow<Map<String, PenguinLifeWasherStatusEntry?>>(emptyMap())
        private val runningOrders =
            MutableStateFlow<Map<String, PenguinLifeWasherRunningOrder>>(emptyMap())
        private val isLoading = MutableStateFlow(true)
        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)
        private val refreshExecutor = RefreshExecutor(networkWatcher, log)

        /** 一次性用户消息（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        /** 卡片点击的瞬时提示（未登录指引等）。 */
        fun showMessage(message: String) {
            _messages.tryEmit(message)
        }

        init {
            viewModelScope.launch {
                // 未登录时清运行单内存，设备短状态保留展示；刷新由首页统一触发。
                sessionStore.session.collect { session ->
                    if (!session.isLoggedIn) {
                        runningOrders.value = emptyMap()
                    }
                }
            }
        }

        /** 卡片状态流。 */
        private val sessionState =
            combine(sessionStore.session, sessionStore.isHydrated) { session, hydrated ->
                session to hydrated
            }
        val cardState: StateFlow<PenguinLifeWasherCardUiState> =
            combine(
                entries,
                runningOrders,
                isLoading,
                sessionState,
                scannedStore.entries,
            ) { entryMap, orders, loading, (session, hydrated), scanned ->
                val persistent =
                    presetDevices +
                        scanned.map { item ->
                            PenguinLifeWasherPreset(goodsId = item.goodsId, name = item.name)
                        }
                val persistentIds = persistent.map { preset -> preset.goodsId }.toSet()
                val ephemeral =
                    orders.keys
                        .filter { goodsId -> goodsId !in persistentIds }
                        .sorted()
                        .map { goodsId ->
                            PenguinLifeWasherPreset(
                                goodsId = goodsId,
                                name = PenguinLifeWasherDevices.FALLBACK_NAME,
                            )
                        }
                PenguinLifeWasherCardUiState(
                    isLoading = loading,
                    isLoggedIn = session.isLoggedIn,
                    isSessionHydrated = hydrated,
                    devices = persistent + ephemeral,
                    entries = entryMap,
                    runningOrders = orders,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue =
                    PenguinLifeWasherCardUiState(devices = presetDevices),
            )

        /** 回前台 / 下拉刷新；reason 进入刷新执行器日志。订单与设备状态全部并发。 */
        fun refreshOnEntry(reason: String = "entry") {
            viewModelScope.launch { refreshAwait(reason = reason) }
        }

        /** 下拉刷新等待本次执行结束。 */
        suspend fun refreshAwait(reason: String = "entry") {
            refreshExecutor.run(reason = reason) {
                RefreshAttemptResult(result = refreshOnce())
            }
        }

        private suspend fun refreshOnce(): Result<Unit> =
            OperationTrace.run(log, "washer-card-refresh") {
                try {
                    val scanned = scannedStore.entries.first()
                    val goodsIds =
                        (
                            presetDevices.map { preset -> preset.goodsId } +
                                scanned.map { entry -> entry.goodsId }
                        ).toSet()
                    val (listResult, entriesResult) =
                        coroutineScope {
                            val orders =
                                async {
                                    if (sessionStore.session.value.isLoggedIn) {
                                        refreshRunningOrders(goodsIds)
                                    } else {
                                        runningOrders.value = emptyMap()
                                        Result.success(false)
                                    }
                                }
                            val devices = async { refreshDeviceEntries(goodsIds) }
                            orders.await() to devices.await()
                        }
                    val error = listResult.exceptionOrNull() ?: entriesResult.exceptionOrNull()
                    if (error == null) {
                        if (listResult.getOrDefault(false)) {
                            pruneScannedDevices(scanned)
                        }
                        success("washer card refreshed")
                        Result.success(Unit)
                    } else {
                        failure(error, "washer card refresh failed")
                        Result.failure(error)
                    }
                } finally {
                    isLoading.value = false
                }
            }

        /**
         * 设备短状态并发获取；传输失败计入本次刷新失败（执行器据此重试），
         * 业务失败只落空值，避免单台设备停用拖累整卡重试。
         */
        private suspend fun refreshDeviceEntries(goodsIds: Set<String>): Result<Unit> {
            isLoading.value = true
            val transportError = AtomicReference<Throwable?>(null)
            entries.value =
                coroutineScope {
                    goodsIds
                        .map { goodsId ->
                            async {
                                goodsId to
                                    deviceRepository
                                        .fetchWasherDevice(goodsId)
                                        .onFailure { error ->
                                            if (error.penguinLifeBusinessMessageOrNull() == null) {
                                                transportError.compareAndSet(null, error)
                                            }
                                            OperationTrace.failure(log, error, "设备短状态获取失败")
                                        }.getOrNull()
                                        ?.toWasherStatusEntry()
                            }
                        }.awaitAll()
                        .toMap()
                }
            isLoading.value = false
            val error = transportError.get()
            return if (error != null) Result.failure(error) else Result.success(Unit)
        }

        /** 返回 order/list 是否成功（本人会话有效证明，供剔除步骤防误删）。 */
        private suspend fun refreshRunningOrders(preferredGoodsIds: Set<String>): Result<Boolean> {
            val result =
                orderRepository.fetchWasherStatusOrders(
                    pageSize = PAGE_SIZE,
                    displayTag = DISPLAY_TAG_WASH_AND_DRY,
                )
            if (result.isFailure) {
                OperationTrace.failure(log, result.exceptionOrNull(), "运行订单刷新失败，运行单已清空")
                runningOrders.value = refreshRegisteredOrders()
                return Result.failure(
                    result.exceptionOrNull() ?: IllegalStateException("washer order list failed"),
                )
            }
            val own =
                coroutineScope {
                    result
                        .getOrDefault(emptyList())
                        .mapNotNull { item -> item.toWasherRunningOrder(preferredGoodsIds) }
                        .map { order ->
                            async {
                                order
                                    .withServerCompleteTime { orderId ->
                                        orderRepository.fetchOrderDetail(orderId)
                                    }.withFaultText { orderNo ->
                                        orderRepository.fetchFaultSolution(orderNo)
                                    }
                            }
                        }.awaitAll()
                }.associateBy { order -> order.goodsId }
            val registered = refreshRegisteredOrders()
            // 同设备并存时登记单优先（物理上同一台机器不会同时运行两单）。
            runningOrders.value = own + registered
            return Result.success(true)
        }

        /**
         * 扫码登记剔除：无运行单且订单已终结（完成/失效/已退款）即移除，
         * 待支付/退款中、状态未知与传输失败保留待重试。
         */
        private suspend fun pruneScannedDevices(scanned: List<PenguinLifeWasherScannedEntry>) {
            scanned.forEach { entry ->
                if (entry.goodsId in runningOrders.value) {
                    return@forEach
                }
                orderRepository
                    .fetchOrderDetail(entry.orderId, payToken = entry.payToken)
                    .fold(
                        onSuccess = { detail ->
                            // 订单状态未知（响应缺字段）或尚未终结不算终结，防误删。
                            val status = detail.orderStatus
                            if (status != null && PenguinLifeWasherOrderStatus.isTerminal(status)) {
                                removeIfUnchanged(entry)
                            }
                        },
                        onFailure = { error ->
                            // 服务端明确判非（订单不存在等）才移除；传输失败保留待下次。
                            if (error.penguinLifeBusinessMessageOrNull() != null) {
                                removeIfUnchanged(entry)
                            } else {
                                OperationTrace.failure(log, error, "扫码洗衣机订单查询失败，保留登记待重试")
                            }
                        },
                    )
            }
        }

        /**
         * 快照订单仍是当前登记才移除：同机重洗已更新订单引用（新单在跑）时跳过，
         * 防剔除与登记并发下新登记被旧单判定误删。
         */
        private suspend fun removeIfUnchanged(entry: PenguinLifeWasherScannedEntry) {
            val current =
                scannedStore.entries.first().firstOrNull { item -> item.goodsId == entry.goodsId }
            if (current?.orderId == entry.orderId) {
                scannedStore.remove(entry.goodsId)
            }
        }

        /** 登记订单：逐笔按订单号查询运行态与故障（星火用池会话，非星火用本人会话）；终态或会话失效即移除登记。 */
        private suspend fun refreshRegisteredOrders(): Map<String, PenguinLifeWasherRunningOrder> {
            val entries = runningOrderStore.entries.first()
            if (entries.isEmpty()) {
                return emptyMap()
            }
            return coroutineScope {
                entries
                    .map { entry -> async { refreshRegisteredOrder(entry) } }
                    .awaitAll()
                    .filterNotNull()
                    .toMap()
            }
        }

        private suspend fun refreshRegisteredOrder(
            entry: PenguinLifeWasherRunningOrderEntry,
        ): Pair<String, PenguinLifeWasherRunningOrder>? =
            orderRepository
                .fetchOrderDetail(entry.orderId, payToken = entry.payToken)
                .fold(
                    onSuccess = { detail -> handleRegisteredDetail(entry, detail) },
                    onFailure = { error ->
                        handleRegisteredFailure(entry, error)
                        null
                    },
                )

        private suspend fun handleRegisteredDetail(
            entry: PenguinLifeWasherRunningOrderEntry,
            detail: PenguinLifeWasherOrderSnapshot,
        ): Pair<String, PenguinLifeWasherRunningOrder>? {
            val status = detail.orderStatus
            return when {
                status == null -> {
                    // 订单状态未知（响应缺字段）不算终结，保留登记待下次刷新。
                    OperationTrace.event(
                        logger = log,
                        action = "washer-register-unknown-status",
                        category = "process",
                        outcome = null,
                        message = "登记订单状态未知，保留登记待重试 orderId={}",
                        entry.orderId,
                    )
                    null
                }

                PenguinLifeWasherOrderStatus.isTerminal(status) -> {
                    runningOrderStore.remove(entry.orderId)
                    null
                }

                else -> {
                    val order =
                        detail.toWasherRunningOrder(entry.goodsId)?.withFaultText { orderNo ->
                            orderRepository.fetchFaultSolution(orderNo, payToken = entry.payToken)
                        }
                    if (order != null) {
                        entry.goodsId to order
                    } else {
                        // 待支付 / 退款中等非终态保留登记，待下次刷新继续追踪。
                        OperationTrace.event(
                            logger = log,
                            action = "washer-register-nonterminal",
                            category = "process",
                            outcome = null,
                            message = "登记订单尚未终结，保留登记待重试 orderId={} status={}",
                            entry.orderId,
                            status,
                        )
                        null
                    }
                }
            }
        }

        private suspend fun handleRegisteredFailure(
            entry: PenguinLifeWasherRunningOrderEntry,
            error: Throwable,
        ) {
            // 传输失败保留登记待下次刷新重试；服务端明确
            // 判非（已完成 / 判非本单 / token 失效）才移除。
            if (error.penguinLifeBusinessMessageOrNull() == null) {
                OperationTrace.failure(log, error, "登记订单状态查询失败，保留登记待重试")
            } else {
                OperationTrace.failure(log, error, "登记订单判定失效，移除登记")
                runningOrderStore.remove(entry.orderId)
            }
        }

        private companion object {
            const val PAGE_SIZE = "30"
            const val DISPLAY_TAG_WASH_AND_DRY = "001"
            const val MESSAGE_BUFFER = 8
        }
    }
