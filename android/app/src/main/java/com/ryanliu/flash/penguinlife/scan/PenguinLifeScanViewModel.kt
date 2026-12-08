package com.ryanliu.flash.penguinlife.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.PenguinLifeDispenseController
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevicePreferences
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevices
import com.ryanliu.flash.penguinlife.data.UNSUPPORTED_DEVICE_TYPE
import com.ryanliu.flash.penguinlife.data.WASHER_CATEGORY_CODE
import com.ryanliu.flash.penguinlife.data.penguinLifeUserMessage
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeScanViewModel")

/** 扫码页界面状态源：权限 / 取景提示 / 识别→放行。 */
@HiltViewModel
internal class PenguinLifeScanViewModel
    @Inject
    constructor(
        private val deviceRepository: PenguinLifeDeviceRepository,
        private val controller: PenguinLifeDispenseController,
        private val preferences: PenguinLifeDevicePreferences,
    ) : ViewModel() {
        private val liveTipMessage = MutableStateFlow<String?>(null)
        private var liveTipClearJob: Job? = null
        private var lastAcceptedValue: String? = null
        private var lastAcceptedAtMs: Long = 0L
        private var lastDedupLogAtMs: Long = 0L

        /** 识别在途守卫：识别期间帧回调直接忽略（单槽语义，防速扫双开阀）。 */
        private var resolveInFlight = false

        /** 已导航放行的码值：消费后同码不再自动放行（返回扫码页时相机仍对准旧码不重进）。 */
        private var navigatedPayloadValue: String? = null

        /** 成功放行结果（导航一次消费）。 */
        private val _pendingOutcome = MutableStateFlow<PenguinLifeScanOutcome?>(null)

        /** 取景区瞬时提示（2.5 秒自动消退）。 */
        val liveTip: StateFlow<String?> = liveTipMessage.asStateFlow()

        /** 成功放行结果；页面导航消费后复位。 */
        val pendingOutcome: StateFlow<PenguinLifeScanOutcome?> = _pendingOutcome.asStateFlow()

        /** 开阀瞬间直读抵扣开关当前值，规避 stateIn 初值窗口。 */
        private suspend fun currentUsePointsDiscount(): Boolean =
            preferences.usePointsDiscount.first()

        /** 成功放行结果已消费（导航后复位，并记住码值防同码自动重放）。 */
        fun onScannedConsumed() {
            navigatedPayloadValue = lastAcceptedValue
            _pendingOutcome.value = null
        }

        /** 逐帧二维码回调：解析 → 去重 → 识别 → 按品类放行（饮水机开阀回主页，洗衣机进选程序页）。 */
        fun onBarcodeRawValue(rawValue: String) {
            val payload = PenguinLifeScanQrParser.parse(rawValue)
            if (payload == null) {
                showLiveTip(PenguinLifeScanScreenCopy.UNSUPPORTED_QR)
                OperationTrace.event(
                    logger = log,
                    action = "scan-decode",
                    category = "process",
                    outcome = "failure",
                    message = "unsupported qr payload",
                )
                return
            }
            val now = System.currentTimeMillis()
            val skip =
                payload.value == navigatedPayloadValue ||
                    (
                        payload.value == lastAcceptedValue &&
                            now - lastAcceptedAtMs < DEDUP_WINDOW_MS
                    ) ||
                    resolveInFlight
            if (skip) {
                if (now - lastDedupLogAtMs >= DEDUP_WINDOW_MS) {
                    lastDedupLogAtMs = now
                    OperationTrace.event(
                        logger = log,
                        action = "scan-dedup",
                        category = "process",
                        outcome = null,
                        message = "duplicate qr ignored",
                    )
                }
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
                    OperationTrace.run(log, "scan-resolve") {
                        resolvePayloadBody(payload)
                    }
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
                        OperationTrace.failure(log, error, "scan resolve failed")
                    },
                    onSuccess = { scanV2 ->
                        when {
                            scanV2.isWaterDispenser -> {
                                // 预设设备直接自动点击其原有格（扫一扫格保持入口位）；
                                // 非预设机才登记槽位，第一格切换为该设备相位。
                                val preset =
                                    PenguinLifeDevices.ALL.firstOrNull {
                                        it.goodsId == scanV2.goodsId
                                    }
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
                                    usePointsDiscount = currentUsePointsDiscount(),
                                )
                                _pendingOutcome.value = PenguinLifeScanOutcome.NavigateHome
                                logWaterResolved(scanV2.goodsId)
                            }

                            scanV2.categoryCode == WASHER_CATEGORY_CODE -> {
                                // 洗衣机等价于点击卡片：进选程序页正常下单，支付成功后
                                // 由详情页登记常驻主页卡（见 WasherViewModel）。
                                val preset =
                                    PenguinLifeWasherDevices.ALL.firstOrNull {
                                        it.goodsId == scanV2.goodsId
                                    }
                                _pendingOutcome.value =
                                    PenguinLifeScanOutcome.OpenWasher(
                                        goodsId = scanV2.goodsId,
                                        deviceName =
                                            preset?.name ?: washerDisplayName(scanV2.categoryName),
                                    )
                                logWasherResolved(scanV2.goodsId)
                            }

                            else -> {
                                showLiveTip(UNSUPPORTED_DEVICE_TYPE)
                                logUnsupportedDevice(scanV2.goodsId)
                            }
                        }
                    },
                )
        }

        /** 洗衣机展示名：预设用预设名，非预设用品类名。 */
        private fun washerDisplayName(categoryName: String?): String =
            categoryName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: WASHER_NAME_FALLBACK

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
            const val WASHER_NAME_FALLBACK = "洗衣机"
            const val DEDUP_WINDOW_MS = 2_000L
            const val LIVE_TIP_VISIBLE_MS = 2_500L
        }
    }

private fun logWaterResolved(goodsId: String) {
    OperationTrace.outcome(
        log,
        "success",
        "scan resolved water dispenser goodsId={}",
        goodsId,
    )
}

private fun logWasherResolved(goodsId: String) {
    OperationTrace.outcome(
        log,
        "success",
        "scan resolved washer goodsId={}",
        goodsId,
    )
}

private fun logUnsupportedDevice(goodsId: String) {
    OperationTrace.failure(
        log,
        null,
        "unsupported device type goodsId={}",
        goodsId,
    )
}

/** 扫码放行结果；由页面导航一次消费。 */
internal sealed interface PenguinLifeScanOutcome {
    /** 饮水机已放行开阀：返回主页。 */
    data object NavigateHome : PenguinLifeScanOutcome

    /** 洗衣机：进选程序页下单。 */
    data class OpenWasher(
        val goodsId: String,
        val deviceName: String,
    ) : PenguinLifeScanOutcome
}
