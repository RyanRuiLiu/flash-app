package com.ryanliu.flash.shower.data

import com.ryanliu.flash.shower.data.source.local.ShowerLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerApiConfig
import com.ryanliu.flash.shower.data.source.remote.ShowerLiveDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerRemoteDataSource
import java.util.concurrent.TimeoutException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import timber.log.Timber

/** 浴室状态仓库实现：本地账密 + 实时状态存储 + 远端命令与会话控制。 */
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
        private val accountRevisionState = MutableStateFlow(0L)
        private val isLiveRefreshInFlightState = MutableStateFlow(false)

        override val preferences: StateFlow<ShowerPreferences> = localDataSource.preferences

        override val credentials: StateFlow<ShowerCredentials> = localDataSource.credentials

        override val accountRevision: StateFlow<Long> = accountRevisionState.asStateFlow()

        override val isLiveSocketConnected: StateFlow<Boolean> = liveStateStore.isSocketConnected

        override val deviceOnline: StateFlow<Boolean> = liveStateStore.deviceOnline

        override val doors: StateFlow<List<ShowerDoor>> = liveStateStore.doors

        override val clockSkewSeconds: StateFlow<Double> = liveStateStore.clockSkewSeconds

        override val hasCompletedLiveRefresh: StateFlow<Boolean> =
            liveStateStore.hasCompletedLiveRefresh

        override val liveRefreshFailed: StateFlow<Boolean> = liveStateStore.liveRefreshFailed

        override val liveRefreshErrors: SharedFlow<String> = liveStateStore.liveRefreshErrors

        override val isLiveRefreshInFlight: StateFlow<Boolean> =
            isLiveRefreshInFlightState.asStateFlow()

        override suspend fun setEnabled(enabled: Boolean) {
            localDataSource.setEnabled(enabled)
        }

        override suspend fun saveCredentials(credentials: ShowerCredentials) {
            val previous = this.credentials.value
            localDataSource.saveCredentials(credentials)
            if (shouldBumpAccountRevision(previous, credentials)) {
                accountRevisionState.value += 1L
            }
        }

        override suspend fun clearCredentials() {
            val previous = credentials.value
            localDataSource.clearCredentials()
            if (shouldBumpAccountRevision(previous, ShowerCredentials())) {
                accountRevisionState.value += 1L
            }
        }

        override suspend fun assignDoor(doorId: Int): Result<String> =
            remoteDataSource
                .postJson(
                    path = ShowerApiConfig.PATH_ASSIGN,
                    jsonBody =
                        mapOf(
                            ShowerApiConfig.FIELD_DOOR_NO to doorId,
                            ShowerApiConfig.FIELD_CERT_NO to credentials.value.studentId.trim(),
                            ShowerApiConfig.FIELD_PASSWORD to credentials.value.password,
                        ),
                ).map { envelope -> envelope.snackbarText(fallback = "") }

        override suspend fun settleDoor(): Result<String> =
            remoteDataSource
                .postJson(
                    path = ShowerApiConfig.PATH_SETTLE,
                    jsonBody =
                        mapOf(
                            ShowerApiConfig.FIELD_CERT_NO to credentials.value.studentId.trim(),
                            ShowerApiConfig.FIELD_PASSWORD to credentials.value.password,
                        ),
                ).map { envelope -> envelope.snackbarText(fallback = "") }

        override fun setAppForeground(foreground: Boolean) {
            liveDataSource.setAppForeground(foreground)
        }

        override fun onNetworkAvailable() {
            liveDataSource.onNetworkAvailable()
        }

        override fun setLivePolicyShouldConnect(connected: Boolean) {
            liveDataSource.setPolicyShouldConnect(connected)
        }

        override fun disconnectLive() {
            liveDataSource.disconnect()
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
                // 引导超时统一映射；文案仍走 showerFailureMessage 的「网络异常」回落。
                Timber.w(error, "浴室引导等待超时")
                Result.failure(TimeoutException())
            }

        override fun setLiveSessionEnsureHandler(handler: () -> Unit) {
            liveDataSource.setSessionEnsureHandler(handler)
        }

        override fun setLiveRefreshInFlight(inFlight: Boolean) {
            isLiveRefreshInFlightState.value = inFlight
        }

        override fun applyLiveRefreshOutcome(
            result: Result<Unit>,
            errorMessage: String?,
        ) {
            liveStateStore.applyLiveRefreshOutcome(result = result, errorMessage = errorMessage)
        }

        private fun shouldBumpAccountRevision(
            previous: ShowerCredentials,
            next: ShowerCredentials,
        ): Boolean =
            previous.isConfigured != next.isConfigured ||
                previous.token != next.token ||
                previous.studentId != next.studentId ||
                previous.password != next.password
    }
