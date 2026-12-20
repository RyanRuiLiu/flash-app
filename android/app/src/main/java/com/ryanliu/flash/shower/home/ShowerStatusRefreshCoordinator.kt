package com.ryanliu.flash.shower.home

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkEpochSource
import com.ryanliu.flash.core.network.RefreshAttemptResult
import com.ryanliu.flash.core.network.RefreshExecutor
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerStatusRefreshCoordinator")

/** 浴室状态 WSS 会话协调：刷新经统一执行器单飞；引导等待者的创建由 Mutex 串行。 */
@Singleton
class ShowerStatusRefreshCoordinator
    @Inject
    constructor(
        private val repository: ShowerRepository,
        networkEpochSource: NetworkEpochSource,
        @ShowerCoroutineScope private val scope: CoroutineScope,
    ) {
        private val mutex = Mutex()
        private val executor = RefreshExecutor(networkEpochSource, log)

        init {
            repository.setLiveSessionEnsureHandler {
                scope.launch {
                    refresh()
                }
            }
        }

        /** 主页刷新入口：下拉/回前台/网络恢复统一走本方法。 */
        suspend fun refresh(): Result<Unit> =
            executor.run(reason = "shower") {
                OperationTrace.run(log, "shower-refresh") {
                    val outcome = executeRefresh()
                    outcome.result
                        .onSuccess { success("shower refresh completed") }
                        .onFailure { error -> failure(error, "shower refresh failed") }
                    outcome
                }
            }

        /** 健康会话下拉取权威快照核对（允许执行器按传输失败重试）；不健康时进入 WSS 引导（不重试）。 */
        private suspend fun executeRefresh(): RefreshAttemptResult =
            if (isLiveHealthy()) {
                RefreshAttemptResult(result = repository.reconcileLiveState())
            } else {
                val result =
                    awaitBootstrapWithInFlight {
                        repository.beginLiveBootstrap()
                    }
                val error = result.exceptionOrNull()
                if (error is CancellationException) {
                    throw error
                }
                // WSS 连接生命周期、超时与退避重连由 ShowerLiveDataSource 独占；执行器不重复引导。
                RefreshAttemptResult(result = result, retryable = false)
            }

        private fun isLiveHealthy(): Boolean {
            val state = repository.liveState.value
            return state.hasCompletedLiveRefresh &&
                !state.liveRefreshFailed &&
                state.isSocketConnected
        }

        private suspend fun awaitBootstrapWithInFlight(
            beginWaiter: () -> CompletableDeferred<Result<Unit>>,
        ): Result<Unit> {
            repository.beginLiveRefresh()
            yield()
            delay(IN_FLIGHT_UI_OBSERVE_DELAY_MS)
            return try {
                val snapshotWaiter =
                    mutex.withLock {
                        beginWaiter()
                    }
                val result = repository.awaitLiveBootstrap(snapshotWaiter)
                result.exceptionOrNull()?.let { error ->
                    OperationTrace.failure(log, error, "浴室会话引导失败")
                }
                result
            } finally {
                repository.endLiveRefresh()
            }
        }

        private companion object {
            const val IN_FLIGHT_UI_OBSERVE_DELAY_MS = 1L
        }
    }
