package com.ryanliu.flash.penguinlife.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.penguinlife.PenguinLifeDispenseController
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevicePreferences
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevices
import com.ryanliu.flash.penguinlife.data.UNSUPPORTED_DEVICE_TYPE
import com.ryanliu.flash.penguinlife.data.penguinLifeUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 扫码页界面状态源：权限 / 取景提示 / 识别→放行。 */
@HiltViewModel
internal class PenguinLifeScanViewModel
    @Inject
    constructor(
        private val deviceRepository: PenguinLifeDeviceRepository,
        private val controller: PenguinLifeDispenseController,
        preferences: PenguinLifeDevicePreferences,
    ) : ViewModel() {
        private val liveTipMessage = MutableStateFlow<String?>(null)
        private var liveTipClearJob: Job? = null
        private var lastAcceptedValue: String? = null
        private var lastAcceptedAtMs: Long = 0L

        /** 识别在途守卫：识别期间帧回调直接忽略（单槽语义，防速扫双开阀）。 */
        private var resolveInFlight = false

        /** 成功放行事件（返回主页一次消费）。 */
        private val _pendingScanned = MutableStateFlow(false)

        /** 取景区瞬时提示（2.5 秒自动消退）。 */
        val liveTip: StateFlow<String?> = liveTipMessage.asStateFlow()

        /** 成功放行事件；主页导航消费后复位。 */
        val pendingScanned: StateFlow<Boolean> = _pendingScanned.asStateFlow()

        /** 使用积分抵扣开关（写入入口在设置页）。 */
        val usePointsDiscount: StateFlow<Boolean> =
            preferences.usePointsDiscount.stateIn(
                scope = viewModelScope,
                started = SharingStarted.Eagerly,
                initialValue = false,
            )

        /** 成功放行事件已消费（返回主页后复位）。 */
        fun onScannedConsumed() {
            _pendingScanned.value = false
        }

        /** 逐帧二维码回调：解析 → 去重 → 识别 → 饮水机直接开阀并返回主页。 */
        fun onBarcodeRawValue(rawValue: String) {
            val payload = PenguinLifeScanQrParser.parse(rawValue)
            if (payload == null) {
                showLiveTip(PenguinLifeScanScreenCopy.UNSUPPORTED_QR)
                return
            }
            val now = System.currentTimeMillis()
            val recentDuplicate =
                payload.value == lastAcceptedValue &&
                    now - lastAcceptedAtMs < DEDUP_WINDOW_MS
            if (recentDuplicate || resolveInFlight) {
                return
            }
            lastAcceptedValue = payload.value
            lastAcceptedAtMs = now
            resolveInFlight = true
            resolvePayload(payload)
        }

        private fun resolvePayload(payload: PenguinLifeScanQrPayload) {
            viewModelScope.launch {
                try {
                    resolvePayloadBody(payload)
                } finally {
                    resolveInFlight = false
                }
            }
        }

        private suspend fun resolvePayloadBody(payload: PenguinLifeScanQrPayload) {
            deviceRepository
                .fetchScanV2(
                    idTypeKey = payload.idType.queryKey,
                    idValue = payload.value,
                ).fold(
                    onFailure = { error ->
                        showLiveTip(error.penguinLifeUserMessage())
                    },
                    onSuccess = { scanV2 ->
                        if (!scanV2.isWaterDispenser) {
                            showLiveTip(UNSUPPORTED_DEVICE_TYPE)
                            return@fold
                        }
                        // 预设设备直接自动点击其原有格（扫一扫格保持入口位）；
                        // 非预设机才登记槽位，第一格切换为该设备相位。
                        val preset =
                            PenguinLifeDevices.ALL.firstOrNull { it.goodsId == scanV2.goodsId }
                        val device =
                            preset
                                ?: PenguinLifeDevice(
                                    goodsId = scanV2.goodsId,
                                    name =
                                        scanV2.categoryName
                                            ?.trim()
                                            ?.takeIf { it.isNotEmpty() }
                                            ?: DEVICE_NAME_FALLBACK,
                                )
                        if (preset == null) {
                            controller.registerScannedDevice(device)
                        }
                        controller.start(
                            device = device,
                            usePointsDiscount = usePointsDiscount.value,
                        )
                        _pendingScanned.value = true
                    },
                )
        }

        private fun showLiveTip(message: String) {
            liveTipMessage.value = message
            liveTipClearJob?.cancel()
            liveTipClearJob =
                viewModelScope.launch {
                    delay(LIVE_TIP_VISIBLE_MS)
                    if (liveTipMessage.value == message) {
                        liveTipMessage.value = null
                    }
                }
        }

        private companion object {
            const val DEVICE_NAME_FALLBACK = "饮水机"
            const val DEDUP_WINDOW_MS = 2_000L
            const val LIVE_TIP_VISIBLE_MS = 2_500L
        }
    }
