package com.ryanliu.flash.shower.home

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.network.NetworkEpochSource
import com.ryanliu.flash.core.network.RefreshExecutor
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.showerFailureMessage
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
                    outcome
                        .onSuccess { success("shower refresh completed") }
                        .onFailure { error -> failure(error, "shower refresh failed") }
                    outcome
                }
            }

        /** 健康会话下拉取权威快照核对；仅未健康时才重连引导。 */
        private suspend fun executeRefresh(): Result<Unit> =
            if (isLiveHealthy()) {
                repository.reconcileLiveState()
            } else {
                awaitBootstrapWithInFlight {
                    repository.beginLiveBootstrap()
                }.fold(
                    onSuccess = { Result.success(Unit) },
                    onFailure = { error ->
                        if (error is CancellationException) {
                            throw error
                        }
                        // WSS 引导失败由 ShowerLiveDataSource 的退避任务负责重连，执行器不再重复重试。
                        Result.failure(ShowerLiveBootstrapDeferredException(error))
                    },
                )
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
                    OperationTrace.failure(log, error, "浴室会话引导失败")
                    // 失败信息由状态槽承载（加载失败文案），不再走 Toast 通道。
                    repository.applyLiveRefreshOutcome(result = result)
                }
                result
            } finally {
                repository.setLiveRefreshInFlight(inFlight = false)
            }
        }

        private companion object {
            const val IN_FLIGHT_UI_OBSERVE_DELAY_MS = 1L
        }
    }

/** 引导失败终态：WSS 建连重试由实时数据源独占，避免与执行器重试竞争。 */
private class ShowerLiveBootstrapDeferredException(
    cause: Throwable,
) : Exception(cause)
