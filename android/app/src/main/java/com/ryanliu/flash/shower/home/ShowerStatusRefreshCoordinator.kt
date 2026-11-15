package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.showerFailureMessage
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import timber.log.Timber

/** 浴室状态 WSS 会话协调：Mutex 单飞；soft / ensure / hard 三级。 */
@Singleton
class ShowerStatusRefreshCoordinator
    @Inject
    constructor(
        private val repository: ShowerRepository,
        @ShowerCoroutineScope private val scope: CoroutineScope,
    ) {
        private val mutex = Mutex()
        private var shared: CompletableDeferred<Result<Unit>>? = null

        @Volatile
        private var enabled: Boolean = true

        init {
            repository.setLiveSessionEnsureHandler {
                scope.launch {
                    refresh()
                }
            }
            scope.launch {
                repository.preferences
                    .map { prefs -> prefs.enabled }
                    .distinctUntilChanged()
                    .collect { isEnabled ->
                        enabled = isEnabled
                        if (!isEnabled) {
                            mutex.withLock {
                                repository.disconnectLive()
                            }
                        }
                    }
            }
        }

        /** 主页刷新入口：下拉/回前台/网络恢复统一走本方法。 */
        suspend fun refresh() {
            val ownership = claimSharedRefresh()
            if (!ownership.isOwner) {
                ownership.deferred.await()
                return
            }
            try {
                val result =
                    executeRefresh(shouldConnect = enabled && repository.preferences.value.enabled)
                ownership.deferred.complete(result)
            } finally {
                if (!ownership.deferred.isCompleted) {
                    ownership.deferred.cancel()
                }
                clearShared(ownership.deferred)
            }
        }

        private suspend fun executeRefresh(shouldConnect: Boolean): Result<Unit> =
            if (!shouldConnect) {
                mutex.withLock {
                    repository.setLivePolicyShouldConnect(connected = false)
                }
                Result.success(Unit)
            } else if (isLiveHealthy()) {
                Result.success(Unit)
            } else {
                awaitBootstrapWithInFlight {
                    repository.beginLiveBootstrap()
                }
            }

        private fun isLiveHealthy(): Boolean =
            repository.hasCompletedLiveRefresh.value &&
                !repository.liveRefreshFailed.value &&
                repository.isLiveSocketConnected.value

        private suspend fun awaitBootstrapWithInFlight(
            beginWaiter: () -> CompletableDeferred<Result<Unit>>,
        ): Result<Unit> {
            repository.setLiveRefreshInFlight(inFlight = true)
            repository.applyLiveRefreshOutcome(result = Result.success(Unit))
            yield()
            delay(IN_FLIGHT_UI_OBSERVE_DELAY_MS)
            return try {
                val snapshotWaiter =
                    mutex.withLock {
                        beginWaiter()
                    }
                val result = repository.awaitLiveBootstrap(snapshotWaiter)
                result.exceptionOrNull()?.let { error ->
                    Timber.w(error, "浴室会话引导失败")
                    repository.applyLiveRefreshOutcome(
                        result = result,
                        errorMessage = showerFailureMessage(error),
                    )
                }
                result
            } finally {
                repository.setLiveRefreshInFlight(inFlight = false)
            }
        }

        private suspend fun claimSharedRefresh(): SharedRefreshClaim {
            mutex.withLock {
                val existing = shared
                if (existing != null) {
                    return SharedRefreshClaim(isOwner = false, deferred = existing)
                }
                val created = CompletableDeferred<Result<Unit>>()
                shared = created
                return SharedRefreshClaim(isOwner = true, deferred = created)
            }
        }

        private suspend fun clearShared(deferred: CompletableDeferred<Result<Unit>>) {
            mutex.withLock {
                if (shared === deferred) {
                    shared = null
                }
            }
        }

        private data class SharedRefreshClaim(
            val isOwner: Boolean,
            val deferred: CompletableDeferred<Result<Unit>>,
        )

        private companion object {
            const val IN_FLIGHT_UI_OBSERVE_DELAY_MS = 1L
        }
    }
