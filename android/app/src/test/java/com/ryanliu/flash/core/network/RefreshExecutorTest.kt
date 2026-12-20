package com.ryanliu.flash.core.network

import java.io.IOException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.slf4j.LoggerFactory

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class RefreshExecutorTest {
    private val epoch = MutableStateFlow(0L)
    private val networkEpochSource =
        object : NetworkEpochSource {
            override val networkEpoch = epoch
        }
    private val logger = LoggerFactory.getLogger("RefreshExecutorTest")

    @Test
    fun `transient failure retries then succeeds`() =
        runTest {
            val executor = RefreshExecutor(networkEpochSource, logger)
            var attempts = 0
            val result =
                executor.run("test") {
                    attempts += 1
                    if (attempts < 3) {
                        RefreshAttemptResult(Result.failure(IOException("timeout")))
                    } else {
                        RefreshAttemptResult(Result.success(Unit))
                    }
                }
            assertTrue(result.isSuccess)
            assertEquals(3, attempts)
        }

    @Test
    fun `business failure is not retried`() =
        runTest {
            val executor = RefreshExecutor(networkEpochSource, logger)
            var attempts = 0
            val result =
                executor.run("test") {
                    attempts += 1
                    RefreshAttemptResult(Result.failure(IllegalArgumentException("bad request")))
                }
            assertTrue(result.isFailure)
            assertEquals(1, attempts)
        }

    @Test
    fun `explicit non retryable failure is not retried even when transient`() =
        runTest {
            val executor = RefreshExecutor(networkEpochSource, logger)
            var attempts = 0
            val result =
                executor.run("test") {
                    attempts += 1
                    RefreshAttemptResult(
                        result = Result.failure(IOException("bootstrap unavailable")),
                        retryable = false,
                    )
                }
            assertTrue(result.isFailure)
            assertEquals(1, attempts)
        }

    @Test
    fun `network epoch change cancels attempt and restarts`() =
        runTest {
            val executor = RefreshExecutor(networkEpochSource, logger)
            var attempts = 0
            val job =
                async {
                    executor.run("test") {
                        attempts += 1
                        if (attempts == 1) {
                            delay(10_000)
                        }
                        RefreshAttemptResult(Result.success(Unit))
                    }
                }
            advanceTimeBy(100)
            epoch.value = 1
            advanceUntilIdle()
            assertTrue(job.await().isSuccess)
            assertEquals(2, attempts)
        }

    @Test
    fun `different scopes do not coalesce`() =
        runTest {
            val executor = RefreshExecutor(networkEpochSource, logger)
            var attempts = 0
            val first =
                async {
                    executor.run("first", scope = 1L) {
                        attempts += 1
                        delay(1_000)
                        RefreshAttemptResult(Result.success(Unit))
                    }
                }
            val second =
                async {
                    executor.run("second", scope = 2L) {
                        attempts += 1
                        RefreshAttemptResult(Result.success(Unit))
                    }
                }
            advanceUntilIdle()
            assertTrue(first.await().isSuccess)
            assertTrue(second.await().isSuccess)
            assertEquals(2, attempts)
        }

    @Test
    fun `concurrent requests coalesce into one execution`() =
        runTest {
            val executor = RefreshExecutor(networkEpochSource, logger)
            var attempts = 0
            val first =
                async {
                    executor.run("first") {
                        attempts += 1
                        delay(1_000)
                        RefreshAttemptResult(Result.success(Unit))
                    }
                }
            val second =
                async {
                    executor.run("second") {
                        attempts += 1
                        RefreshAttemptResult(Result.success(Unit))
                    }
                }
            advanceUntilIdle()
            assertTrue(first.await().isSuccess)
            assertTrue(second.await().isSuccess)
            assertEquals(1, attempts)
        }
}
