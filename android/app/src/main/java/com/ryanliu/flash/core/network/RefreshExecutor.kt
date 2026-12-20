package com.ryanliu.flash.core.network

import com.ryanliu.flash.core.logging.OperationTrace
import java.io.IOException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.Logger

/** 单次刷新尝试结果；`retryable=false` 显式禁止执行器重试（由调用方自身策略负责恢复）。 */
internal data class RefreshAttemptResult(
    val result: Result<Unit>,
    val retryable: Boolean = true,
)

/**
 * 网络感知的刷新执行器：每个刷新目标一个实例，由调用方 scope 驱动。
 *
 * - 同一目标同时只执行一次；在途触发记 pending，结束后补跑。
 * - 每次尝试绑定 network epoch；epoch 变化立即取消在途尝试并在新网络上重跑。
 * - 传输类失败按退避重试；业务失败与显式 `retryable=false` 直接返回，不重试。
 */
internal class RefreshExecutor(
    private val networkEpochSource: NetworkEpochSource,
    private val logger: Logger,
) {
    private val mutex = Mutex()
    private var shared: CompletableDeferred<Result<Unit>>? = null
    private var sharedScope: Long = 0L

    suspend fun run(
        reason: String,
        scope: Long = 0L,
        block: suspend (attempt: Int) -> RefreshAttemptResult,
    ): Result<Unit> {
        val claim = claim(scope)
        if (!claim.owner) {
            OperationTrace.event(
                logger = logger,
                action = "refresh-request",
                category = "network",
                outcome = null,
                message = "refresh coalesced reason={} epoch={}",
                reason,
                networkEpochSource.networkEpoch.value,
            )
            return claim.deferred.await()
        }
        return try {
            var result = Result.success(Unit)
            var totalAttempts = 0
            var lastRetryable = true
            var epochChanged: Boolean
            do {
                val epoch = networkEpochSource.networkEpoch.value
                OperationTrace.event(
                    logger = logger,
                    action = "refresh-request",
                    category = "network",
                    outcome = null,
                    message = "refresh started reason={} epoch={}",
                    reason,
                    epoch,
                )
                val outcome = executeAttempts(reason = reason, block = block, epoch = epoch)
                result = outcome.result
                totalAttempts += outcome.attempts
                lastRetryable = outcome.retryable
                epochChanged = networkEpochSource.networkEpoch.value != epoch
            } while (shouldRerun(epochChanged, result, lastRetryable, totalAttempts))
            claim.deferred.complete(result)
            result
        } finally {
            if (!claim.deferred.isCompleted) {
                claim.deferred.cancel()
            }
            clear(claim.deferred)
        }
    }

    private suspend fun executeAttempts(
        reason: String,
        block: suspend (Int) -> RefreshAttemptResult,
        epoch: Long,
    ): AttemptSummary {
        var result: Result<Unit> = Result.failure(IllegalStateException("refresh not started"))
        var retryable = true
        var attempt = 0
        var finished = false
        while (attempt < MAX_ATTEMPTS && !finished) {
            attempt += 1
            OperationTrace.event(
                logger = logger,
                action = "refresh-attempt",
                category = "network",
                outcome = null,
                message = "refresh attempt reason={} epoch={} attempt={}",
                reason,
                epoch,
                attempt,
            )
            val outcome = attempt(block = block, epoch = epoch, attempt = attempt)
            result = outcome.result
            retryable = outcome.retryable
            if (outcome.stale) {
                OperationTrace.event(
                    logger = logger,
                    action = "refresh-stale",
                    category = "network",
                    outcome = null,
                    message =
                        "refresh attempt abandoned after network epoch change " +
                            "epoch={} attempt={}",
                    epoch,
                    attempt,
                )
                finished = true
            } else {
                finished =
                    result.isSuccess ||
                    !retryable ||
                    !isTransient(result.exceptionOrNull()) ||
                    attempt == MAX_ATTEMPTS
            }
            if (!finished) {
                val delayMs = RETRY_DELAYS[attempt - 1]
                OperationTrace.event(
                    logger = logger,
                    action = "refresh-retry",
                    category = "network",
                    outcome = null,
                    message = "refresh retry scheduled reason={} attempt={} delayMs={}",
                    reason,
                    attempt + 1,
                    delayMs,
                )
                delay(delayMs)
            }
        }
        return AttemptSummary(result = result, attempts = attempt, retryable = retryable)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(
        block: suspend (Int) -> RefreshAttemptResult,
        epoch: Long,
        attempt: Int,
    ): AttemptOutcome =
        coroutineScope {
            val stale = AtomicBoolean(false)
            val worker =
                async {
                    try {
                        block(attempt)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        RefreshAttemptResult(result = Result.failure(error))
                    }
                }
            val watcher =
                launch {
                    networkEpochSource.networkEpoch.first { current -> current != epoch }
                    stale.set(true)
                    worker.cancel()
                }
            val outcome =
                try {
                    worker.await()
                } catch (error: CancellationException) {
                    RefreshAttemptResult(result = Result.failure(error), retryable = false)
                } finally {
                    watcher.cancel()
                }
            val staleNow = stale.get()
            AttemptOutcome(
                result = outcome.result,
                retryable = if (staleNow) true else outcome.retryable,
                stale = staleNow,
            )
        }

    private suspend fun claim(scope: Long): Claim =
        mutex.withLock {
            val existing = shared
            if (existing != null && sharedScope == scope) {
                return Claim(owner = false, deferred = existing)
            }
            val created = CompletableDeferred<Result<Unit>>()
            shared = created
            sharedScope = scope
            Claim(owner = true, deferred = created)
        }

    private suspend fun clear(deferred: CompletableDeferred<Result<Unit>>) {
        mutex.withLock {
            if (shared === deferred) {
                shared = null
            }
        }
    }

    private fun shouldRerun(
        epochChanged: Boolean,
        result: Result<Unit>,
        retryable: Boolean,
        totalAttempts: Int,
    ): Boolean =
        epochChanged &&
            !result.isSuccess &&
            retryable &&
            totalAttempts < MAX_TOTAL_ATTEMPTS

    private fun isTransient(error: Throwable?): Boolean =
        error is IOException || error is TimeoutException

    private data class Claim(
        val owner: Boolean,
        val deferred: CompletableDeferred<Result<Unit>>,
    )

    private data class AttemptOutcome(
        val result: Result<Unit>,
        val retryable: Boolean,
        val stale: Boolean,
    )

    private data class AttemptSummary(
        val result: Result<Unit>,
        val attempts: Int,
        val retryable: Boolean,
    )

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_TOTAL_ATTEMPTS = 6
        val RETRY_DELAYS = longArrayOf(1_000L, 3_000L)
    }
}
