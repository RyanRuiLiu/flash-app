package com.ryanliu.flash.penguinlife.washer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPendingOrder
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCoordinator
import com.ryanliu.flash.penguinlife.data.washer.toWasherOrderListItem
import com.ryanliu.flash.penguinlife.data.washer.toWasherPendingOrder
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.penguinLifeUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 洗衣机选程序 ViewModel；协调器管状态，待支付订单由 order/list 提供。 */
@HiltViewModel
internal class PenguinLifeWasherViewModel
    @Inject
    constructor(
        private val coordinator: PenguinLifeWasherSessionCoordinator,
        private val remote: PenguinLifeRemoteDataSource,
    ) : ViewModel() {
        private val pendingOrders =
            MutableStateFlow<List<PenguinLifeWasherPendingOrder>>(emptyList())
        private val pendingOrdersError = MutableStateFlow<String?>(null)
        private var pendingJob: Job? = null
        private var startedGoodsId: String? = null

        /** 页面状态；协调器状态 + 服务端待支付列表。 */
        val uiState: StateFlow<PenguinLifeWasherUiState> =
            combine(
                coordinator.state,
                pendingOrders,
                pendingOrdersError,
            ) { state, pending, error ->
                state.toWasherUiState().copy(
                    pendingOrders = pending,
                    pendingOrdersError = error,
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(WHILE_SUBSCRIBED_MS),
                initialValue = coordinator.state.value.toWasherUiState(),
            )

        /** 进入页面时加载设备、SKU 与待支付订单；同 goodsId 只加载一次设备。 */
        fun start(
            goodsId: String,
            deviceName: String,
        ) {
            refreshPendingOrders(goodsId)
            if (startedGoodsId == goodsId) {
                return
            }
            startedGoodsId = goodsId
            coordinator.start(
                goodsId = goodsId,
                imei = "",
                deviceName = deviceName,
            )
        }

        /** 处理页面操作；支付相关操作必须由 UI 传入 Activity。 */
        fun onAction(
            action: PenguinLifeWasherAction,
            activity: android.app.Activity?,
        ) {
            when (action) {
                is PenguinLifeWasherAction.SelectSku -> {
                    coordinator.selectSku(action.skuId)
                }

                is PenguinLifeWasherAction.ToggleAttach -> {
                    coordinator.toggleAttach(action.attachSkuId)
                }

                PenguinLifeWasherAction.Confirm -> {
                    coordinator.confirmAndPay(activity)
                }

                PenguinLifeWasherAction.RetryPay -> {
                    coordinator.retryPay(activity)
                }

                PenguinLifeWasherAction.CancelUnpaid -> {
                    coordinator.cancelUnpaid()
                }

                PenguinLifeWasherAction.Reload -> {
                    reload()
                }

                is PenguinLifeWasherAction.ContinuePendingOrder -> {
                    pendingOrders.value
                        .firstOrNull { order -> order.orderId == action.orderId }
                        ?.let { order -> coordinator.continuePendingOrder(order, activity) }
                }

                is PenguinLifeWasherAction.CancelPendingOrder -> {
                    cancelPendingOrder(action.orderId)
                }
            }
        }

        private fun cancelPendingOrder(orderId: String) {
            val order =
                pendingOrders.value.firstOrNull { pending -> pending.orderId == orderId }
                    ?: return
            val goodsId = startedGoodsId ?: return
            viewModelScope.launch {
                coordinator
                    .cancelPendingOrder(order)
                    .onSuccess { refreshPendingOrders(goodsId) }
                    .onFailure { error ->
                        pendingOrdersError.value =
                            error.penguinLifeUserMessage()
                    }
            }
        }

        private fun refreshPendingOrders(goodsId: String) {
            pendingJob?.cancel()
            pendingJob =
                viewModelScope.launch {
                    val result =
                        remote.orderList(
                            fields =
                                mapOf(
                                    PenguinLifeApiConfig.FIELD_PAGE to "1",
                                    PenguinLifeApiConfig.FIELD_PAGE_SIZE to "50",
                                    PenguinLifeApiConfig.FIELD_ORDER_STATUS to STATUS_PENDING_QUERY,
                                    PenguinLifeApiConfig.FIELD_DISPLAY_TAG to
                                        DISPLAY_TAG_WASH_AND_DRY,
                                ),
                        )
                    val items =
                        result
                            .getOrNull()
                            ?.data
                            ?.let { payload ->
                                runCatching {
                                    (payload as? kotlinx.serialization.json.JsonObject)
                                        ?.get("list")
                                        ?.let { list ->
                                            (list as? kotlinx.serialization.json.JsonArray)
                                                ?.mapNotNull { element ->
                                                    val item =
                                                        element as?
                                                            kotlinx.serialization.json.JsonObject
                                                    item?.toWasherOrderListItem()
                                                }
                                        }
                                }.getOrNull()
                            }
                    if (items == null) {
                        pendingOrders.value = emptyList()
                        pendingOrdersError.value =
                            (result.exceptionOrNull() ?: IllegalStateException("订单加载失败"))
                                .penguinLifeUserMessage()
                        return@launch
                    }
                    pendingOrdersError.value = null
                    pendingOrders.value =
                        items.mapNotNull { item ->
                            item.toWasherPendingOrder(goodsId)
                        }
                }
        }

        private fun reload() {
            val goodsId = startedGoodsId ?: return
            startedGoodsId = null
            start(goodsId, "")
        }

        private companion object {
            const val WHILE_SUBSCRIBED_MS = 5_000L
            const val STATUS_PENDING_QUERY = "100"
            const val DISPLAY_TAG_WASH_AND_DRY = "001"
        }
    }
