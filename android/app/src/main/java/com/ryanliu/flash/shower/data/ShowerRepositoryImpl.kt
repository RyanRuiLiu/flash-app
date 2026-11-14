package com.ryanliu.flash.shower.data

import com.ryanliu.flash.shower.data.source.local.ShowerLocalDataSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 浴室状态仓库实现：本地账密 + 实时喷头 SSOT。 */
@Singleton
class ShowerRepositoryImpl
    @Inject
    constructor(
        private val localDataSource: ShowerLocalDataSource,
    ) : ShowerRepository {
        private val accountRevisionState = MutableStateFlow(0L)
        private val isLiveSocketConnectedState = MutableStateFlow(false)
        private val deviceOnlineState = MutableStateFlow(false)
        private val doorsState = MutableStateFlow<List<ShowerDoor>>(emptyList())
        private val clockSkewSecondsState = MutableStateFlow(0.0)
        private val hasCompletedLiveRefreshState = MutableStateFlow(false)
        private val isLiveRefreshInFlightState = MutableStateFlow(false)
        private val liveRefreshFailedState = MutableStateFlow(false)
        private val liveRefreshErrorsFlow = MutableSharedFlow<String>(extraBufferCapacity = 1)

        override val preferences: StateFlow<ShowerPreferences> = localDataSource.preferences

        override val credentials: StateFlow<ShowerCredentials> = localDataSource.credentials

        override val accountRevision: StateFlow<Long> = accountRevisionState.asStateFlow()

        override val isLiveSocketConnected: StateFlow<Boolean> =
            isLiveSocketConnectedState.asStateFlow()

        override val deviceOnline: StateFlow<Boolean> = deviceOnlineState.asStateFlow()

        override val doors: StateFlow<List<ShowerDoor>> = doorsState.asStateFlow()

        override val clockSkewSeconds: StateFlow<Double> = clockSkewSecondsState.asStateFlow()

        override val hasCompletedLiveRefresh: StateFlow<Boolean> =
            hasCompletedLiveRefreshState.asStateFlow()

        override val isLiveRefreshInFlight: StateFlow<Boolean> =
            isLiveRefreshInFlightState.asStateFlow()

        override val liveRefreshFailed: StateFlow<Boolean> = liveRefreshFailedState.asStateFlow()

        override val liveRefreshErrors: SharedFlow<String> = liveRefreshErrorsFlow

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

        override fun publishLiveState(
            isSocketConnected: Boolean,
            deviceOnline: Boolean,
            doors: List<ShowerDoor>,
            clockSkewSeconds: Double,
            hasCompletedLiveRefresh: Boolean,
        ) {
            isLiveSocketConnectedState.value = isSocketConnected
            deviceOnlineState.value = deviceOnline
            doorsState.value = doors
            clockSkewSecondsState.value = clockSkewSeconds
            hasCompletedLiveRefreshState.value = hasCompletedLiveRefresh
        }

        override fun setLiveRefreshInFlight(inFlight: Boolean) {
            isLiveRefreshInFlightState.value = inFlight
        }

        override fun applyLiveRefreshOutcome(
            result: Result<Unit>,
            errorMessage: String?,
        ) {
            if (result.isSuccess) {
                liveRefreshFailedState.value = false
            } else {
                liveRefreshFailedState.value = true
                if (!errorMessage.isNullOrBlank()) {
                    liveRefreshErrorsFlow.tryEmit(errorMessage.trim())
                }
            }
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
