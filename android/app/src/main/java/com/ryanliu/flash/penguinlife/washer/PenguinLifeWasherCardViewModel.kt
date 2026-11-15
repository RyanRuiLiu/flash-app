package com.ryanliu.flash.penguinlife.washer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset
import com.ryanliu.flash.penguinlife.data.washer.parseWasherOrderListItems
import com.ryanliu.flash.penguinlife.data.washer.toWasherRunningOrder
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 洗衣机卡设备格相位。 */
enum class PenguinLifeWasherCardPhase {
    Idle,
    Running,
}

/** 首页洗衣机卡状态源：`order/list` 使用中订单匹配预设设备。 */
@HiltViewModel
class PenguinLifeWasherCardViewModel
    @Inject
    constructor(
        private val remote: PenguinLifeRemoteDataSource,
    ) : ViewModel() {
        /** 设备清单（开发期配置）。 */
        val devices: List<PenguinLifeWasherPreset> = PenguinLifeWasherDevices.ALL

        private val runningGoodsIds = MutableStateFlow<Set<String>>(emptySet())

        /** 各设备相位。 */
        val phases: StateFlow<Map<String, PenguinLifeWasherCardPhase>> =
            runningGoodsIds
                .map { ids ->
                    devices.associate { device ->
                        device.goodsId to
                            if (device.goodsId in ids) {
                                PenguinLifeWasherCardPhase.Running
                            } else {
                                PenguinLifeWasherCardPhase.Idle
                            }
                    }
                }.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.Eagerly,
                    initialValue = emptyMap(),
                )

        /** 回前台 / 下拉刷新：拉取使用中订单。 */
        fun refreshOnEntry() {
            viewModelScope.launch {
                val result =
                    remote.orderList(
                        fields =
                            mapOf(
                                PenguinLifeApiConfig.FIELD_PAGE to "1",
                                PenguinLifeApiConfig.FIELD_PAGE_SIZE to "50",
                                PenguinLifeApiConfig.FIELD_DISPLAY_TAG to
                                    DISPLAY_TAG_WASH_AND_DRY,
                            ),
                    )
                val items = parseWasherOrderListItems(result.getOrNull()?.data)
                val presetIds = devices.map { device -> device.goodsId }.toSet()
                runningGoodsIds.value =
                    items
                        .mapNotNull { item -> item.toWasherRunningOrder(goodsIds = presetIds) }
                        .map { order -> order.goodsId }
                        .toSet()
            }
        }

        private companion object {
            const val DISPLAY_TAG_WASH_AND_DRY = "001"
        }
    }
