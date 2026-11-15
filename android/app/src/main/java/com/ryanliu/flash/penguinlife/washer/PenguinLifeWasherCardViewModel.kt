package com.ryanliu.flash.penguinlife.washer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.toWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderRepository
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrder
import com.ryanliu.flash.penguinlife.data.washer.parseWasherOrderListItems
import com.ryanliu.flash.penguinlife.data.washer.toWasherRunningOrder
import com.ryanliu.flash.penguinlife.data.washer.withFaultSolution
import com.ryanliu.flash.penguinlife.data.washer.withServerCompleteTime
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.session.PenguinLifeLocalSessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

/** 首页洗衣机卡 UI 状态（metric 行数据源）。 */
internal data class PenguinLifeWasherCardUiState(
    val isLoading: Boolean = true,
    val isLoggedIn: Boolean = false,
    val entries: Map<String, PenguinLifeWasherStatusEntry?> = emptyMap(),
    val runningOrders: Map<String, PenguinLifeWasherRunningOrder> = emptyMap(),
)

/** 首页洗衣机卡状态源：设备短状态 + 当前用户运行中订单。 */
@HiltViewModel
internal class PenguinLifeWasherCardViewModel
    @Inject
    constructor(
        private val remote: PenguinLifeRemoteDataSource,
        private val deviceRepository: PenguinLifeDeviceRepository,
        private val orderRepository: PenguinLifeWasherOrderRepository,
        private val sessionStore: PenguinLifeLocalSessionStore,
    ) : ViewModel() {
        /** 设备清单（开发期配置）。 */
        val devices: List<PenguinLifeWasherPreset> = PenguinLifeWasherDevices.ALL

        private val entries =
            MutableStateFlow<Map<String, PenguinLifeWasherStatusEntry?>>(emptyMap())
        private val runningOrders =
            MutableStateFlow<Map<String, PenguinLifeWasherRunningOrder>>(emptyMap())
        private val isLoading = MutableStateFlow(true)
        private var refreshJob: Job? = null

        init {
            refreshOnEntry()
            viewModelScope.launch {
                // 未登录 → 登录跃迁时再刷一次，补齐运行中订单；登出清运行单内存，
                // 设备短状态保留展示。
                var loggedIn = false
                sessionStore.session.collect { session ->
                    val wasLoggedIn = loggedIn
                    loggedIn = session.isLoggedIn
                    if (!wasLoggedIn && loggedIn) {
                        refreshOnEntry()
                    }
                    if (!loggedIn) {
                        runningOrders.value = emptyMap()
                    }
                }
            }
        }

        /** 卡片状态流。 */
        val cardState: StateFlow<PenguinLifeWasherCardUiState> =
            combine(
                entries,
                runningOrders,
                isLoading,
                sessionStore.session,
            ) { entryMap, orders, loading, session ->
                PenguinLifeWasherCardUiState(
                    isLoading = loading,
                    isLoggedIn = session.isLoggedIn,
                    entries = entryMap,
                    runningOrders = orders,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = PenguinLifeWasherCardUiState(),
            )

        /** 回前台 / 下拉刷新；进行中时跳过本次触发。订单与设备状态全部并发。 */
        fun refreshOnEntry() {
            if (refreshJob?.isActive == true) {
                return
            }
            refreshJob =
                viewModelScope.launch {
                    val goodsIds = devices.map { device -> device.goodsId }.toSet()
                    coroutineScope {
                        val orders =
                            async {
                                if (sessionStore.session.value.isLoggedIn) {
                                    refreshRunningOrders(goodsIds)
                                } else {
                                    runningOrders.value = emptyMap()
                                }
                            }
                        val entries = async { refreshDeviceEntries(goodsIds) }
                        orders.await()
                        entries.await()
                    }
                }
        }

        private suspend fun refreshDeviceEntries(goodsIds: Set<String>) {
            isLoading.value = true
            entries.value =
                coroutineScope {
                    goodsIds
                        .map { goodsId ->
                            async {
                                goodsId to
                                    deviceRepository
                                        .fetchWasherDevice(goodsId)
                                        .onFailure { error ->
                                            Timber.w(error, "设备短状态获取失败")
                                        }.getOrNull()
                                        ?.toWasherStatusEntry()
                            }
                        }.awaitAll()
                        .toMap()
                }
            isLoading.value = false
        }

        private suspend fun refreshRunningOrders(goodsIds: Set<String>) {
            val result =
                remote.orderList(
                    fields =
                        mapOf(
                            PenguinLifeApiConfig.FIELD_PAGE to "1",
                            PenguinLifeApiConfig.FIELD_PAGE_SIZE to PAGE_SIZE,
                            PenguinLifeApiConfig.FIELD_ORDER_STATUS to STATUS_PAID_QUERY,
                            PenguinLifeApiConfig.FIELD_DISPLAY_TAG to DISPLAY_TAG_WASH_AND_DRY,
                        ),
                )
            if (result.isFailure) {
                Timber.w(result.exceptionOrNull(), "运行订单刷新失败，运行单已清空")
                runningOrders.value = emptyMap()
                return
            }
            runningOrders.value =
                coroutineScope {
                    parseWasherOrderListItems(result.getOrNull()?.data)
                        .mapNotNull { item -> item.toWasherRunningOrder(goodsIds) }
                        .map { order ->
                            async {
                                order
                                    .withServerCompleteTime { orderId ->
                                        orderRepository.fetchOrderDetail(orderId)
                                    }.withFaultSolution { orderNo ->
                                        orderRepository.fetchFaultSolution(orderNo)
                                    }
                            }
                        }.awaitAll()
                }.associateBy { order -> order.goodsId }
        }

        private companion object {
            const val PAGE_SIZE = "30"
            const val STATUS_PAID_QUERY = "500"
            const val DISPLAY_TAG_WASH_AND_DRY = "001"
        }
    }
