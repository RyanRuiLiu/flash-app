package com.ryanliu.flash.shower.data

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.source.local.ShowerLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerApiConfig
import com.ryanliu.flash.shower.data.source.remote.ShowerApiEnvelope
import com.ryanliu.flash.shower.data.source.remote.ShowerHoldResumeDto
import com.ryanliu.flash.shower.data.source.remote.ShowerHoldStatusDto
import com.ryanliu.flash.shower.data.source.remote.ShowerJson
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerRemoteDataSource
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerRepositoryImpl")

/** 浴室状态仓库实现：本地凭据 + 实时状态存储 + 远端命令与会话控制。 */
@Singleton
@Suppress("TooManyFunctions")
class ShowerRepositoryImpl
    @Inject
    constructor(
        private val localDataSource: ShowerLocalDataSource,
        private val liveStateStore: ShowerLiveStateStore,
        private val remoteDataSource: ShowerRemoteDataSource,
        private val liveDataSource: ShowerLiveDataSource,
    ) : ShowerRepository {
        private val isLiveRefreshInFlightState = MutableStateFlow(false)

        override val credentials: StateFlow<ShowerCredentials> = localDataSource.credentials

        override val isLiveSocketConnected: StateFlow<Boolean> = liveStateStore.isSocketConnected

        override val deviceOnline: StateFlow<Boolean> = liveStateStore.deviceOnline

        override val doors: StateFlow<List<ShowerDoor>> = liveStateStore.doors

        override val clockSkewSeconds: StateFlow<Double> = liveStateStore.clockSkewSeconds

        override val hasCompletedLiveRefresh: StateFlow<Boolean> =
            liveStateStore.hasCompletedLiveRefresh

        override val liveRefreshFailed: StateFlow<Boolean> = liveStateStore.liveRefreshFailed

        override val isLiveRefreshInFlight: StateFlow<Boolean> =
            isLiveRefreshInFlightState.asStateFlow()

        override suspend fun saveCredentials(credentials: ShowerCredentials) {
            localDataSource.saveCredentials(credentials)
        }

        override suspend fun assignDoor(
            doorId: Int,
            pair: ShowerCredentialPair,
        ): Result<String> =
            remoteDataSource
                .postJson(
                    path = ShowerApiConfig.PATH_ASSIGN,
                    jsonBody =
                        mapOf(
                            ShowerApiConfig.FIELD_DOOR_NO to doorId,
                            ShowerApiConfig.FIELD_CERT_NO to pair.studentId.trim(),
                            ShowerApiConfig.FIELD_PASSWORD to pair.password,
                        ),
                ).map { envelope -> envelope.toastText(fallback = "") }

        override suspend fun settleDoor(pair: ShowerCredentialPair): Result<String> =
            remoteDataSource
                .postJson(
                    path = ShowerApiConfig.PATH_SETTLE,
                    jsonBody =
                        mapOf(
                            ShowerApiConfig.FIELD_CERT_NO to pair.studentId.trim(),
                            ShowerApiConfig.FIELD_PASSWORD to pair.password,
                        ),
                ).map { envelope -> envelope.toastText(fallback = "") }

        override suspend fun waterOpen(doorNo: Int): Result<Unit> =
            remoteDataSource.waterOpen(doorNo).map { envelope -> requireOk(envelope) }

        override suspend fun waterClose(doorNo: Int): Result<Unit> =
            remoteDataSource.waterClose(doorNo).map { envelope -> requireOk(envelope) }

        override suspend fun waterDoorStatuses(): Result<Map<Int, Int>> =
            remoteDataSource.waterStatus().mapCatching { raw -> parseWaterDoorStatuses(raw) }

        private val holdStateFlow = MutableStateFlow(ShowerHoldState.NONE)

        override val holdState: StateFlow<ShowerHoldState> = holdStateFlow.asStateFlow()

        override suspend fun refreshHoldStatus(): Result<ShowerHoldState> =
            remoteDataSource
                .getJsonOrNotFound(ShowerApiConfig.PATH_HOLD)
                .mapCatching { raw ->
                    val state =
                        if (raw == null) {
                            ShowerHoldState.NONE
                        } else {
                            ShowerJson
                                .decodeFromString<ShowerHoldStatusDto>(
                                    raw,
                                ).state
                                .toHoldState()
                        }
                    holdStateFlow.value = state
                    state
                }

        override suspend fun setHold(): Result<ShowerHoldState> =
            remoteDataSource
                .postJsonRaw(ShowerApiConfig.PATH_HOLD, emptyMap())
                .mapCatching { raw ->
                    val state =
                        ShowerJson
                            .decodeFromString<ShowerHoldStatusDto>(
                                raw,
                            ).state
                            .toHoldState()
                    holdStateFlow.value = state
                    state
                }

        override suspend fun resumePower(): Result<ShowerResumeOutcome> =
            remoteDataSource
                .postJsonRaw(ShowerApiConfig.PATH_HOLD_RESUME, emptyMap())
                .mapCatching { raw ->
                    val outcome =
                        ShowerJson
                            .decodeFromString<ShowerHoldResumeDto>(
                                raw,
                            ).outcome
                            .toResumeOutcome()
                    holdStateFlow.value = ShowerHoldState.NONE
                    outcome
                }

        override fun setAppForeground(foreground: Boolean) {
            liveDataSource.setAppForeground(foreground)
        }

        override fun onDefaultNetworkChanged() {
            liveDataSource.onDefaultNetworkChanged()
        }

        override fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>> {
            liveDataSource.setPolicyShouldConnect(connected = true)
            return liveDataSource.beginForceReconnect()
        }

        override suspend fun awaitLiveBootstrap(
            waiter: CompletableDeferred<Result<Unit>>,
        ): Result<Unit> =
            try {
                withTimeout(ShowerApiConfig.BOOTSTRAP_TIMEOUT_MS) {
                    waiter.await()
                }
            } catch (error: TimeoutCancellationException) {
                // 引导超时统一映射；文案仍走 showerFailureMessage 的「网络异常，请稍后重试」回落。
                OperationTrace.failure(log, error, "浴室引导等待超时")
                Result.failure(TimeoutException())
            }

        override suspend fun reconcileLiveState(): Result<Unit> = liveDataSource.reconcileSnapshot()

        override fun setLiveSessionEnsureHandler(handler: () -> Unit) {
            liveDataSource.setSessionEnsureHandler(handler)
        }

        override fun setLiveRefreshInFlight(inFlight: Boolean) {
            isLiveRefreshInFlightState.value = inFlight
        }

        override fun applyLiveRefreshOutcome(result: Result<Unit>) {
            liveStateStore.applyLiveRefreshOutcome(result = result)
        }

        /** 命令结果只认 `status=ok`；失败抛出服务端终态文案供 Toast。 */
        private fun requireOk(envelope: ShowerApiEnvelope) {
            if (!envelope.isOk) {
                throw IllegalStateException(
                    envelope.terminalMessage.ifBlank { envelope.reasonCode },
                )
            }
        }

        /** `water/status` → `door_no → status 原始字节`；仅认 `status=ok` 响应。 */
        private fun parseWaterDoorStatuses(raw: String): Map<Int, Int> {
            val root = Json.parseToJsonElement(raw).jsonObject
            val data = root["data"] as? JsonObject ?: error("water/status 缺少 data")
            val boards = data["boards"]?.jsonArray ?: error("water/status 缺少 boards")
            return boards
                .mapNotNull { board -> board as? JsonObject }
                .flatMap { board -> board["doors"]?.jsonArray ?: emptyList() }
                .mapNotNull { door ->
                    val obj = door as? JsonObject ?: return@mapNotNull null
                    val doorNo = obj["door_no"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val status = obj["status"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    doorNo to status
                }.toMap()
        }
    }

private fun String.toHoldState(): ShowerHoldState =
    when (this) {
        "pending" -> ShowerHoldState.PENDING
        "arming" -> ShowerHoldState.ARMING
        "applied" -> ShowerHoldState.APPLIED
        else -> error("未知 hold state: $this")
    }

private fun String.toResumeOutcome(): ShowerResumeOutcome =
    when (this) {
        "resumed" -> ShowerResumeOutcome.RESUMED
        "cancelled" -> ShowerResumeOutcome.CANCELLED
        "not-holding" -> ShowerResumeOutcome.NOT_HOLDING
        else -> error("未知 resume outcome: $this")
    }
