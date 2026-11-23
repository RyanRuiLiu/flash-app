package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerRepository
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 浴室状态主页卡 ViewModel 回归：hold 切换方向（未延长→开启文案，已延长→恢复文案）、
 * 刷新与动作失败文案、切换防重入。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ShowerStatusCardViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(testDispatcher + SupervisorJob())

    private lateinit var repository: FakeShowerRepository
    private lateinit var messageBus: ShowerHomeMessageBus
    private lateinit var viewModel: ShowerStatusCardViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeShowerRepository()
        messageBus = ShowerHomeMessageBus()
        viewModel =
            ShowerStatusCardViewModel(
                repository = repository,
                commandCoordinator =
                    ShowerSessionCommandCoordinator(
                        repository = repository,
                        messageBus = messageBus,
                        scope = scope,
                    ),
                messageBus = messageBus,
                refreshCoordinator = ShowerStatusRefreshCoordinator(repository, scope),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun toggleHold_notHeld_enablesAndPostsEnabledMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(false)
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("已开启今晚延长服务"), messages)
            assertTrue(repository.holdActive.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_held_resumesAndPostsResumedMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(true)
            repository.holdActive.value = true
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "resumePower"), repository.calls)
            assertEquals(listOf("已恢复常规关机"), messages)
            assertFalse(repository.holdActive.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_refreshFailure_postsFailureAndSkipsAction() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.failure(IllegalStateException("服务端原文"))
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold"), repository.calls)
            assertEquals(listOf("服务端原文"), messages)
            assertFalse(repository.holdActive.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_actionFailure_postsNetworkMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(false)
            repository.setHoldResult = Result.failure(IOException())
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("网络异常，请稍后重试"), messages)
            assertFalse(repository.holdActive.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_reentrantCall_skipsSecondRound() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(false)
            // 刷新挂起期间保持 in-flight：第二次点击被防重入挡下。
            repository.refreshGate = CompletableDeferred()
            viewModel.toggleHold()
            viewModel.toggleHold()
            repository.refreshGate?.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("已开启今晚延长服务"), messages)
            messageJob.cancel()
        }

    private val messages = mutableListOf<String>()

    /** UNDISPATCHED 订阅：先于同步执行的切换链发射（消息流无重放，订阅前发射会丢失）。 */
    private fun collectMessages(scope: CoroutineScope): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            messageBus.asFlow().collect { message -> messages += message }
        }

    /** 全成员空实现 + hold 路径可编程与调用记录。 */
    private class FakeShowerRepository : ShowerRepository {
        override val holdActive = MutableStateFlow(false)
        var refreshHoldResult: Result<Boolean> = Result.success(false)
        var setHoldResult: Result<Unit> = Result.success(Unit)
        var resumePowerResult: Result<Unit> = Result.success(Unit)

        /** 非 null 时刷新在此挂起，用于构造切换进行中的窗口。 */
        var refreshGate: CompletableDeferred<Unit>? = null

        val calls = mutableListOf<String>()

        override val credentials: MutableStateFlow<ShowerCredentials> =
            MutableStateFlow(ShowerCredentials(apikey = "", pairs = emptyList()))

        override val isLiveSocketConnected: MutableStateFlow<Boolean> = MutableStateFlow(false)

        override val deviceOnline: MutableStateFlow<Boolean> = MutableStateFlow(false)

        override val doors: MutableStateFlow<List<ShowerDoor>> = MutableStateFlow(emptyList())

        override val clockSkewSeconds: MutableStateFlow<Double> = MutableStateFlow(0.0)

        override val hasCompletedLiveRefresh: MutableStateFlow<Boolean> = MutableStateFlow(false)

        override val isLiveRefreshInFlight: MutableStateFlow<Boolean> = MutableStateFlow(false)

        override val liveRefreshFailed: MutableStateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun saveCredentials(credentials: ShowerCredentials) = Unit

        override suspend fun assignDoor(
            doorId: Int,
            pair: ShowerCredentialPair,
        ): Result<String> = Result.success("")

        override suspend fun settleDoor(pair: ShowerCredentialPair): Result<String> =
            Result.success("")

        override suspend fun waterOpen(doorNo: Int): Result<Unit> = Result.success(Unit)

        override suspend fun waterClose(doorNo: Int): Result<Unit> = Result.success(Unit)

        override suspend fun waterDoorStatuses(): Result<Map<Int, Int>> = Result.success(emptyMap())

        override suspend fun refreshHoldStatus(): Result<Boolean> {
            calls += "refreshHold"
            refreshGate?.await()
            return refreshHoldResult.onSuccess { held -> holdActive.value = held }
        }

        override suspend fun setHold(): Result<Unit> {
            calls += "setHold"
            return setHoldResult.onSuccess { holdActive.value = true }
        }

        override suspend fun resumePower(): Result<Unit> {
            calls += "resumePower"
            return resumePowerResult.onSuccess { holdActive.value = false }
        }

        override fun setAppForeground(foreground: Boolean) = Unit

        override fun onNetworkAvailable() = Unit

        override fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>> =
            CompletableDeferred(Result.success(Unit))

        override suspend fun awaitLiveBootstrap(
            waiter: CompletableDeferred<Result<Unit>>,
        ): Result<Unit> = waiter.await()

        override fun setLiveSessionEnsureHandler(handler: () -> Unit) = Unit

        override fun setLiveRefreshInFlight(inFlight: Boolean) = Unit

        override fun applyLiveRefreshOutcome(result: Result<Unit>) = Unit
    }
}
