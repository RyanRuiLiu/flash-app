package com.ryanliu.flash.penguinlife.washer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherScannedStore
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCoordinator
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 洗衣机选程序 ViewModel；协调器管状态，页面只做映射与动作转发。 */
@HiltViewModel
internal class PenguinLifeWasherViewModel
    @Inject
    constructor(
        private val coordinator: PenguinLifeWasherSessionCoordinator,
        private val scannedStore: PenguinLifeWasherScannedStore,
    ) : ViewModel() {
        /**
         * 已在本页启动的 goodsId；null = 未启动。
         * 协调器是单例（活过页面），新 ViewModel 订阅首帧会拿到上页残留状态——
         * 启动前一律以加载态呈现。
         */
        private val startedGoodsId = MutableStateFlow<String?>(null)

        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性操作反馈（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        init {
            combine(coordinator.state, startedGoodsId) { state, started ->
                val mapped = state.toWasherUiState()
                if (mapped.goodsId.isNotEmpty() && started != mapped.goodsId) {
                    null
                } else {
                    state.penguinLifeWasherFeedback()
                }
            }.distinctUntilChanged()
                .onEach { feedback ->
                    feedback?.let { message -> _messages.tryEmit(message) }
                }.launchIn(viewModelScope)
            viewModelScope.launch {
                // 支付成功即登记扫码洗衣机（Running = 已支付且设备已启动）：
                // 预设机主页卡常驻不登记；登记携带订单引用供卡片判终结，同机重洗更新。
                coordinator.state.collect { state ->
                    if (state !is PenguinLifeWasherSessionState.Running) {
                        return@collect
                    }
                    val session = state.session
                    if (PenguinLifeWasherDevices.ALL.any { preset ->
                            preset.goodsId ==
                                session.goodsId
                        }
                    ) {
                        return@collect
                    }
                    val orderId = session.detailOrderId ?: return@collect
                    scannedStore.register(
                        PenguinLifeWasherScannedEntry(
                            goodsId = session.goodsId,
                            name = session.deviceName,
                            orderId = orderId,
                            payToken = session.payToken,
                            createdAt = System.currentTimeMillis(),
                        ),
                    )
                }
            }
        }

        /** 页面状态。 */
        val uiState: StateFlow<PenguinLifeWasherUiState> =
            combine(coordinator.state, startedGoodsId) { state, started ->
                val mapped = state.toWasherUiState()
                if (mapped.goodsId.isNotEmpty() && started != mapped.goodsId) {
                    PenguinLifeWasherUiState()
                } else {
                    mapped
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(WHILE_SUBSCRIBED_MS),
                initialValue = PenguinLifeWasherUiState(),
            )

        /** 进入页面时加载设备、SKU 与附加商品；同 goodsId 只加载一次设备。 */
        fun start(
            goodsId: String,
            deviceName: String,
        ) {
            if (startedGoodsId.value == goodsId) {
                return
            }
            coordinator.start(
                goodsId = goodsId,
                imei = "",
                deviceName = deviceName,
            )
            startedGoodsId.value = goodsId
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

                PenguinLifeWasherAction.Reload -> {
                    reload()
                }
            }
        }

        private fun reload() {
            val goodsId = startedGoodsId.value ?: return
            startedGoodsId.value = null
            start(goodsId, "")
        }

        private companion object {
            const val WHILE_SUBSCRIBED_MS = 5_000L
            const val MESSAGE_BUFFER = 8
        }
    }
