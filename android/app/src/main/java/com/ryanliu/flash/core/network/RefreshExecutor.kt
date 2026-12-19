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

/**
 * 网络感知的刷新执行器：每个刷新目标一个实例，由调用方 scope 驱动。
 *
 * - 同一目标同时只执行一次；在途触发记 pending，结束后补跑。
 * - 每次尝试绑定 network epoch；epoch 变化立即取消在途尝试并在新网络上重跑。
 * - 传输类失败按退避重试；业务失败直接返回，不重试。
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
        block: suspend (attempt: Int) -> Result<Unit>,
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
                epochChanged = networkEpochSource.networkEpoch.value != epoch
            } while (epochChanged && !result.isSuccess && totalAttempts < MAX_TOTAL_ATTEMPTS)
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
        block: suspend (Int) -> Result<Unit>,
        epoch: Long,
    ): AttemptSummary {
        var result: Result<Unit> = Result.failure(IllegalStateException("refresh not started"))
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
        return AttemptSummary(result = result, attempts = attempt)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(
        block: suspend (Int) -> Result<Unit>,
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
                        Result.failure(error)
                    }
                }
            val watcher =
                launch {
                    networkEpochSource.networkEpoch.first { current -> current != epoch }
                    stale.set(true)
                    worker.cancel()
                }
            val result =
                try {
                    worker.await()
                } catch (error: CancellationException) {
                    Result.failure(error)
                } finally {
                    watcher.cancel()
                }
            AttemptOutcome(result = result, stale = stale.get())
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

    private fun isTransient(error: Throwable?): Boolean =
        error is IOException || error is TimeoutException

    private data class Claim(
        val owner: Boolean,
        val deferred: CompletableDeferred<Result<Unit>>,
    )

    private data class AttemptOutcome(
        val result: Result<Unit>,
        val stale: Boolean,
    )

    private data class AttemptSummary(
        val result: Result<Unit>,
        val attempts: Int,
    )

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_TOTAL_ATTEMPTS = 6
        val RETRY_DELAYS = longArrayOf(1_000L, 3_000L)
    }
}
