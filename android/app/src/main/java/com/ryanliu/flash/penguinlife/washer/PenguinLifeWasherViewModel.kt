package com.ryanliu.flash.penguinlife.washer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/** 洗衣机选程序 ViewModel；协调器管状态，页面只做映射与动作转发。 */
@HiltViewModel
internal class PenguinLifeWasherViewModel
    @Inject
    constructor(
        private val coordinator: PenguinLifeWasherSessionCoordinator,
    ) : ViewModel() {
        private var startedGoodsId: String? = null

        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 一次性操作反馈（Toast 通道，不回放）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        init {
            coordinator.state
                .map { state -> state.penguinLifeWasherFeedback() }
                .distinctUntilChanged()
                .onEach { feedback ->
                    feedback?.let { message -> _messages.tryEmit(message) }
                }.launchIn(viewModelScope)
        }

        /** 页面状态。 */
        val uiState: StateFlow<PenguinLifeWasherUiState> =
            coordinator.state
                .map { state -> state.toWasherUiState() }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(WHILE_SUBSCRIBED_MS),
                    initialValue = coordinator.state.value.toWasherUiState(),
                )

        /** 进入页面时加载设备、SKU 与附加商品；同 goodsId 只加载一次设备。 */
        fun start(
            goodsId: String,
            deviceName: String,
        ) {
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
            }
        }

        private fun reload() {
            val goodsId = startedGoodsId ?: return
            startedGoodsId = null
            start(goodsId, "")
        }

        private companion object {
            const val WHILE_SUBSCRIBED_MS = 5_000L
            const val MESSAGE_BUFFER = 8
        }
    }
