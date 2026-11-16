package com.ryanliu.flash.penguinlife

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevicePreferences
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevices
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** 设备控制卡界面状态源：相位 / 提示 / 积分抵扣开关读取。 */
@HiltViewModel
class PenguinLifeDeviceControlCardViewModel
    @Inject
    constructor(
        private val controller: PenguinLifeDispenseController,
        preferences: PenguinLifeDevicePreferences,
    ) : ViewModel() {
        /** 设备清单（开发期配置）。 */
        val devices: List<PenguinLifeDevice> = PenguinLifeDevices.ALL

        /** 扫一扫槽位：最近一次扫码放行的设备；null = 未扫过。 */
        val scannedDevice: StateFlow<PenguinLifeDevice?> = controller.scannedDevice

        /** 各设备相位。 */
        val phases: StateFlow<Map<String, PenguinLifeDevicePhase>> = controller.phases

        /** 开停过程提示（Toast 通道）。 */
        val messages: SharedFlow<String> = controller.messages

        /** 使用积分抵扣开关（写入入口在设置页）。 */
        val usePointsDiscount: StateFlow<Boolean> =
            preferences.usePointsDiscount.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false,
            )

        /** 点击设备格：空闲开阀，出水中结算。 */
        fun onDeviceTap(device: PenguinLifeDevice) {
            val phase = phases.value[device.goodsId] ?: PenguinLifeDevicePhase.Idle
            if (phase == PenguinLifeDevicePhase.Idle) {
                controller.start(device = device, usePointsDiscount = usePointsDiscount.value)
            }
            if (phase == PenguinLifeDevicePhase.Running) {
                controller.stop(device.goodsId)
            }
        }
    }
