package com.ryanliu.flash.penguinlife

import com.ryanliu.flash.penguinlife.data.PenguinLifeAdmissionBlockedException
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceGoodsRoute
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeDeviceSessionFacts
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterAdmissionMode
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterSyncPollDecision
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterSyncRepository
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterSyncSnapshot
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterUnlockRequest
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterUnlockSnapshot
import com.ryanliu.flash.penguinlife.data.blockFreshIfSoftInUse
import com.ryanliu.flash.penguinlife.data.buildSessionFacts
import com.ryanliu.flash.penguinlife.data.buildWaterUnlockPromotionsJson
import com.ryanliu.flash.penguinlife.data.evaluateWaterSyncPoll
import com.ryanliu.flash.penguinlife.data.isWaterDispenser
import com.ryanliu.flash.penguinlife.data.penguinLifeUserMessage
import com.ryanliu.flash.penguinlife.data.resolveGoodsRoute
import com.ryanliu.flash.penguinlife.data.resolveOutlineCoordinates
import com.ryanliu.flash.penguinlife.data.resolveWaterAdmissionMode
import com.ryanliu.flash.penguinlife.data.runAfterPaySettlement
import com.ryanliu.flash.penguinlife.data.runDispenseAdmission
import com.ryanliu.flash.penguinlife.data.runWaterAfterPayQuietPrep
import com.ryanliu.flash.penguinlife.data.validateAfterPaymentIdentity
import com.ryanliu.flash.penguinlife.di.PenguinLifeCoroutineScope
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** 设备格相位。 */
sealed interface PenguinLifeDevicePhase {
    /** 空闲：水滴图标 + 设备名，点击开阀。 */
    data object Idle : PenguinLifeDevicePhase

    /** 开水请求中：不可点。 */
    data object Starting : PenguinLifeDevicePhase

    /**
     * 出水中：扫光底，点击结算。
     */
    data object Running : PenguinLifeDevicePhase

    /** 停水 / 结算中：不可点。 */
    data object Stopping : PenguinLifeDevicePhase
}

/** 开停编排（应用级）：相位跨页面保留，出水不因离开首页中断。 */
@Singleton
@Suppress("TooManyFunctions")
class PenguinLifeDispenseController
    @Inject
    constructor(
        private val deviceRepository: PenguinLifeDeviceRepository,
        private val waterSyncRepository: PenguinLifeWaterSyncRepository,
        @PenguinLifeCoroutineScope private val scope: CoroutineScope,
    ) {
        private val jobs = ConcurrentHashMap<String, Job>()

        /** 出水会话的 skuId（结算轮询用），准入成功即记录、结算完成移除。 */
        private val activeSkuIds = ConcurrentHashMap<String, String>()

        private val _phases = MutableStateFlow<Map<String, PenguinLifeDevicePhase>>(emptyMap())

        /** 各设备相位（缺省 [PenguinLifeDevicePhase.Idle]）。 */
        val phases: StateFlow<Map<String, PenguinLifeDevicePhase>> = _phases.asStateFlow()

        private val _messages = MutableSharedFlow<String>(extraBufferCapacity = MESSAGE_BUFFER)

        /** 非致命与致命提示（Toast 通道）。 */
        val messages: SharedFlow<String> = _messages.asSharedFlow()

        private fun setPhase(
            goodsId: String,
            phase: PenguinLifeDevicePhase,
        ) {
            _phases.update { it + (goodsId to phase) }
        }

        private fun message(text: String) {
            _messages.tryEmit(text)
        }

        private fun fatal(
            goodsId: String,
            text: String,
        ) {
            message(text)
            setPhase(goodsId, PenguinLifeDevicePhase.Idle)
        }

        /** 点击空闲设备格：准入 → 开阀 → 出水轮询。 */
        fun start(
            device: PenguinLifeDevice,
            usePointsDiscount: Boolean,
        ) {
            if (jobs.containsKey(device.goodsId)) {
                return
            }
            setPhase(device.goodsId, PenguinLifeDevicePhase.Starting)
            val job =
                scope.launch {
                    runStart(device = device, usePointsDiscount = usePointsDiscount)
                }
            jobs[device.goodsId] = job
            job.invokeOnCompletion { jobs.remove(device.goodsId, job) }
        }

        /** 点击出水中设备格：结束用水 → 结算。 */
        fun stop(goodsId: String) {
            val running = jobs[goodsId] ?: return
            running.cancel()
            val skuId = activeSkuIds.remove(goodsId)
            setPhase(goodsId, PenguinLifeDevicePhase.Stopping)
            val job =
                scope.launch {
                    try {
                        runStop(goodsId = goodsId, skuId = skuId)
                    } catch (error: CancellationException) {
                        // 停水任务被取消时结算链中断：相位必须离开 Stopping，否则该格不可恢复。
                        setPhase(goodsId, PenguinLifeDevicePhase.Idle)
                        throw error
                    }
                }
            jobs[goodsId] = job
            job.invokeOnCompletion { jobs.remove(goodsId, job) }
        }

        private suspend fun runStart(
            device: PenguinLifeDevice,
            usePointsDiscount: Boolean,
        ) {
            val goodsId = device.goodsId
            runDispenseAdmission(
                deviceRepository = deviceRepository,
                waterSyncRepository = waterSyncRepository,
                device = device,
                usePointsDiscount = usePointsDiscount,
            ).fold(
                onFailure = { error ->
                    if (error !is PenguinLifeAdmissionBlockedException) {
                        Timber.w(error, "开阀准入意外失败")
                    }
                    fatal(goodsId, admissionFailureText(error))
                },
                onSuccess = { facts ->
                    activeSkuIds[goodsId] = facts.skuId
                    val unlockIds: UnlockIds =
                        if (facts.admissionMode == PenguinLifeWaterAdmissionMode.Resume) {
                            UnlockIds(orderNo = "", msgId = "")
                        } else {
                            val fresh = runFreshUnlock(facts = facts)
                            if (fresh == null) {
                                activeSkuIds.remove(goodsId)
                                return
                            }
                            UnlockIds(orderNo = fresh.orderNo, msgId = fresh.msgId)
                        }
                    setPhase(goodsId, PenguinLifeDevicePhase.Running)
                    pollUntilSettled(
                        goodsId = goodsId,
                        skuId = facts.skuId,
                        orderNo = unlockIds.orderNo.orEmpty(),
                        alreadyInStoppingPhase = false,
                    )
                },
            )
        }

        private suspend fun runFreshUnlock(
            facts: PenguinLifeDeviceSessionFacts,
        ): PenguinLifeWaterUnlockSnapshot? {
            val prep =
                runWaterAfterPayQuietPrep(
                    deviceRepository = deviceRepository,
                    facts = facts,
                    onNonFatalMessage = ::message,
                )
            val unlock =
                if (prep.isFailure) {
                    val prepError = prep.exceptionOrNull()!!
                    Timber.w(prepError, "后付静默预检失败")
                    fatal(facts.goodsId, prepError.penguinLifeUserMessage())
                    null
                } else {
                    runUnlock(
                        facts = facts,
                        usePointsInPromotions = prep.getOrThrow().usePointsInPromotions,
                    )
                }
            return when {
                unlock == null -> {
                    null
                }

                !waterSyncRepository.awaitMsgSyncAck(unlock.msgId) -> {
                    fatal(facts.goodsId, DEVICE_RESPONSE_TIMEOUT)
                    null
                }

                else -> {
                    unlock
                }
            }
        }

        private suspend fun runUnlock(
            facts: PenguinLifeDeviceSessionFacts,
            usePointsInPromotions: Boolean,
        ): PenguinLifeWaterUnlockSnapshot? =
            waterSyncRepository
                .unlock(
                    PenguinLifeWaterUnlockRequest(
                        skuId = facts.skuId,
                        imei = facts.imei,
                        lat = facts.lat,
                        lng = facts.lng,
                        promotionsJson =
                            buildWaterUnlockPromotionsJson(
                                usePointsInPromotions = usePointsInPromotions,
                            ),
                    ),
                ).fold(
                    onFailure = { error ->
                        Timber.w(error, "开阀失败")
                        fatal(facts.goodsId, error.penguinLifeUserMessage())
                        null
                    },
                    onSuccess = { it },
                )

        private suspend fun runStop(
            goodsId: String,
            skuId: String?,
        ) {
            waterSyncRepository.endWater(goodsId).fold(
                onFailure = { error ->
                    Timber.w(error, "结束用水失败")
                    fatal(goodsId, error.penguinLifeUserMessage().ifBlank { SETTLE_FAILED })
                },
                onSuccess = {
                    if (skuId != null) {
                        pollUntilSettled(
                            goodsId = goodsId,
                            skuId = skuId,
                            orderNo = "",
                            alreadyInStoppingPhase = true,
                        )
                    } else {
                        setPhase(goodsId, PenguinLifeDevicePhase.Idle)
                    }
                },
            )
        }

        private suspend fun pollUntilSettled(
            goodsId: String,
            skuId: String,
            orderNo: String,
            alreadyInStoppingPhase: Boolean,
        ) {
            var settled = false
            while (!settled) {
                waterSyncRepository
                    .waterSync(skuId)
                    .fold(
                        onFailure = { error ->
                            Timber.w(error, "出水轮询失败")
                            fatal(goodsId, error.penguinLifeUserMessage())
                            settled = true
                        },
                        onSuccess = { snapshot ->
                            settled =
                                handlePollDecision(
                                    goodsId = goodsId,
                                    snapshot = snapshot,
                                    orderNo = orderNo,
                                    alreadyInStoppingPhase = alreadyInStoppingPhase,
                                )
                        },
                    )
            }
        }

        private suspend fun handlePollDecision(
            goodsId: String,
            snapshot: PenguinLifeWaterSyncSnapshot?,
            orderNo: String,
            alreadyInStoppingPhase: Boolean,
        ): Boolean =
            when (val decision = evaluateWaterSyncPoll(snapshot)) {
                PenguinLifeWaterSyncPollDecision.ContinueImmediate -> {
                    false
                }

                PenguinLifeWaterSyncPollDecision.ContinueAfterDelay -> {
                    delay(WATER_SYNC_POLL_MS)
                    false
                }

                PenguinLifeWaterSyncPollDecision.UsageEnded -> {
                    message(USAGE_ENDED)
                    setPhase(goodsId, PenguinLifeDevicePhase.Idle)
                    true
                }

                is PenguinLifeWaterSyncPollDecision.ReadyToSettle -> {
                    if (!alreadyInStoppingPhase) {
                        setPhase(goodsId, PenguinLifeDevicePhase.Stopping)
                    }
                    val settleOrderNo = decision.orderNo.ifBlank { orderNo }
                    val succeeded =
                        runAfterPaySettlement(
                            waterSyncRepository = waterSyncRepository,
                            orderNo = settleOrderNo,
                            onNonFatalMessage = ::message,
                            onFatalMessage = { text -> fatal(goodsId, text) },
                        )
                    if (succeeded) {
                        setPhase(goodsId, PenguinLifeDevicePhase.Idle)
                    }
                    true
                }

                PenguinLifeWaterSyncPollDecision.DeviceFault -> {
                    fatal(goodsId, DEVICE_FAULT)
                    true
                }
            }

        private data class UnlockIds(
            val orderNo: String,
            val msgId: String,
        )

        private companion object {
            const val FALLBACK_FATAL = "操作失败"
            const val SETTLE_FAILED = "结算失败"
            const val USAGE_ENDED = "使用结束"
            const val DEVICE_FAULT = "设备故障"
            const val DEVICE_RESPONSE_TIMEOUT = "设备响应超时"
            const val WATER_SYNC_POLL_MS = 1_500L
            const val MESSAGE_BUFFER = 8
        }
    }

private fun admissionFailureText(error: Throwable): String =
    (error as? PenguinLifeAdmissionBlockedException)?.message
        ?: error.penguinLifeUserMessage()
