package com.ryanliu.flash.shower.home

import com.ryanliu.flash.core.network.NetworkEpochSource
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerHoldState
import com.ryanliu.flash.shower.data.ShowerLiveState
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.ShowerResumeOutcome
import java.io.IOException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浴室刷新单飞回归测试：并发刷新合并为一次引导，健康会话走快照核对。
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal class ShowerStatusRefreshCoordinatorTest {
    private val networkEpochSource =
        object : NetworkEpochSource {
            override val networkEpoch = MutableStateFlow(0L)
        }

    private class FakeShowerRepository(
        healthy: Boolean,
    ) : ShowerRepository {
        val bootstrapCalls = AtomicInteger(0)
        val reconcileCalls = AtomicInteger(0)
        var reconcileResult: Result<Unit> = Result.success(Unit)
        var bootstrapResult: Result<Unit> = Result.success(Unit)

        override val credentials: MutableStateFlow<ShowerCredentials> =
            MutableStateFlow(ShowerCredentials())

        override val liveState: MutableStateFlow<ShowerLiveState> =
            MutableStateFlow(
                ShowerLiveState(
                    isSocketConnected = healthy,
                    deviceOnline = true,
                    hasCompletedLiveRefresh = healthy,
                ),
            )

        override suspend fun saveCredentials(credentials: ShowerCredentials) = Unit

        override suspend fun assignDoor(
            doorId: Int,
            pair: ShowerCredentialPair,
        ): Result<String> = Result.success("")

        override suspend fun settleDoor(pair: ShowerCredentialPair): Result<String> =
            Result.success("")

        override suspend fun releaseDoor(doorNo: Int): Result<String> = Result.success("")

        override suspend fun waterOpen(doorNo: Int): Result<Unit> = Result.success(Unit)

        override suspend fun waterClose(doorNo: Int): Result<Unit> = Result.success(Unit)

        override suspend fun waterDoorStatuses(): Result<Map<Int, Int>> = Result.success(emptyMap())

        override val holdState = MutableStateFlow(ShowerHoldState.NONE)

        override suspend fun refreshHoldStatus(): Result<ShowerHoldState> =
            Result.success(holdState.value)

        override suspend fun setHold(): Result<ShowerHoldState> =
            Result.success(ShowerHoldState.PENDING)

        override suspend fun resumePower(): Result<ShowerResumeOutcome> =
            Result.success(ShowerResumeOutcome.RESUMED)

        override fun setAppForeground(foreground: Boolean) = Unit

        override fun onDefaultNetworkChanged() = Unit

        override fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>> {
            bootstrapCalls.incrementAndGet()
            return CompletableDeferred(bootstrapResult)
        }

        override suspend fun awaitLiveBootstrap(
            waiter: CompletableDeferred<Result<Unit>>,
        ): Result<Unit> = waiter.await()

        override suspend fun reconcileLiveState(): Result<Unit> {
            reconcileCalls.incrementAndGet()
            return reconcileResult
        }

        override fun setLiveSessionEnsureHandler(handler: () -> Unit) = Unit

        override fun beginLiveRefresh() {
            liveState.value =
                liveState.value.copy(isLiveRefreshInFlight = true, liveRefreshFailed = false)
        }

        override fun endLiveRefresh() {
            liveState.value = liveState.value.copy(isLiveRefreshInFlight = false)
        }

        fun setHealthy(value: Boolean) {
            liveState.value =
                liveState.value.copy(
                    isSocketConnected = value,
                    hasCompletedLiveRefresh = value,
                )
        }
    }

    @Test
    fun healthySession_reconcilesWithoutBootstrap() =
        runTest {
            val repository = FakeShowerRepository(healthy = true)
            val coordinator = ShowerStatusRefreshCoordinator(repository, networkEpochSource, this)
            coordinator.refresh()
            // 健康会话：拉取权威快照核对，不触发引导。
            assertEquals(1, repository.reconcileCalls.get())
            assertEquals(0, repository.bootstrapCalls.get())
        }

    @Test
    fun healthySession_reconcileFailure_retriesWithoutMarkingLiveFailed() =
        runTest {
            val repository = FakeShowerRepository(healthy = true)
            repository.reconcileResult = Result.failure(IOException("断网"))
            val coordinator = ShowerStatusRefreshCoordinator(repository, networkEpochSource, this)
            val result = coordinator.refresh()
            // 传输失败由执行器重试三次；核对失败不置实时状态失败标志。
            assertTrue(result.isFailure)
            assertEquals(3, repository.reconcileCalls.get())
            assertEquals(0, repository.bootstrapCalls.get())
            assertFalse(repository.liveState.value.liveRefreshFailed)
        }

    @Test
    fun concurrentRefreshes_mergeIntoSingleBootstrap() =
        runTest {
            val repository = FakeShowerRepository(healthy = false)
            val coordinator = ShowerStatusRefreshCoordinator(repository, networkEpochSource, this)
            val first = async { coordinator.refresh() }
            val second = async { coordinator.refresh() }
            advanceUntilIdle()
            first.await()
            second.await()
            // 并发合并：两次调用只触发一次引导，不进入快照核对。
            assertEquals(1, repository.bootstrapCalls.get())
            assertEquals(0, repository.reconcileCalls.get())
            assertFalse(repository.liveState.value.isLiveRefreshInFlight)
        }

    @Test
    fun failedBootstrap_doesNotRetryAndClearsInFlight() =
        runTest {
            val failing = FakeShowerRepository(healthy = false)
            failing.bootstrapResult = Result.failure(IOException("断"))
            val coordinator = ShowerStatusRefreshCoordinator(failing, networkEpochSource, this)
            val result = coordinator.refresh()
            advanceUntilIdle()
            assertTrue(result.isFailure)
            // 建连重试由实时数据源独占，执行器不得再次触发引导。
            assertEquals(1, failing.bootstrapCalls.get())
            assertFalse(failing.liveState.value.isLiveRefreshInFlight)
        }

    @Test
    fun bootstrapTimeout_doesNotRetryInExecutor() =
        runTest {
            val repository = FakeShowerRepository(healthy = false)
            repository.bootstrapResult = Result.failure(TimeoutException())
            val coordinator = ShowerStatusRefreshCoordinator(repository, networkEpochSource, this)
            val result = coordinator.refresh()
            advanceUntilIdle()
            assertTrue(result.isFailure)
            assertEquals(1, repository.bootstrapCalls.get())
            assertFalse(repository.liveState.value.isLiveRefreshInFlight)
        }
}
