package com.ryanliu.flash.shower.home

import com.ryanliu.flash.core.network.NetworkEpochSource
import com.ryanliu.flash.shower.data.ShowerAuthRepository
import com.ryanliu.flash.shower.data.ShowerAuthSession
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerHoldState
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.ShowerResumeOutcome
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 浴室状态主页卡 ViewModel 回归：hold 四态切换方向、成功文案、失败文案与防重入。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ShowerStatusCardViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(testDispatcher + SupervisorJob())
    private val networkEpochSource =
        object : NetworkEpochSource {
            override val networkEpoch = MutableStateFlow(0L)
        }

    private lateinit var repository: FakeShowerRepository
    private val authRepository = FakeShowerAuthRepository()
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
                        authRepository = authRepository,
                        messageBus = messageBus,
                        scope = scope,
                    ),
                messageBus = messageBus,
                refreshCoordinator =
                    ShowerStatusRefreshCoordinator(repository, networkEpochSource, scope),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun toggleHold_none_setsPendingAndPostsPendingMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.NONE)
            repository.setHoldResult = Result.success(ShowerHoldState.PENDING)
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("已预约今晚延长服务，将在触发窗内生效"), messages)
            assertEquals(ShowerHoldState.PENDING, repository.holdState.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_none_setHoldReturnsArming_postsArmingMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.NONE)
            repository.setHoldResult = Result.success(ShowerHoldState.ARMING)
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("延长布防已写入，等待拨钟"), messages)
            assertEquals(ShowerHoldState.ARMING, repository.holdState.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_pending_resumesAndPostsCancelledMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.PENDING)
            repository.holdState.value = ShowerHoldState.PENDING
            repository.resumePowerResult = Result.success(ShowerResumeOutcome.CANCELLED)
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "resumePower"), repository.calls)
            assertEquals(listOf("已取消今晚延长服务（尚未生效）"), messages)
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_applied_resumesAndPostsResumedMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.APPLIED)
            repository.holdState.value = ShowerHoldState.APPLIED
            repository.resumePowerResult = Result.success(ShowerResumeOutcome.RESUMED)
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "resumePower"), repository.calls)
            assertEquals(listOf("已恢复常规电源计划"), messages)
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_problemFailure_postsServerDetailAndKeepsState() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.APPLIED)
            repository.holdState.value = ShowerHoldState.APPLIED
            repository.resumePowerResult = Result.failure(IllegalStateException("等对账补完后重试"))
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "resumePower"), repository.calls)
            assertEquals(listOf("等对账补完后重试"), messages)
            assertEquals(ShowerHoldState.APPLIED, repository.holdState.value)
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
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
            messageJob.cancel()
        }

    @Test
    fun toggleHold_actionFailure_postsNetworkMessage() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.NONE)
            repository.setHoldResult = Result.failure(IOException())
            viewModel.toggleHold()
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("网络异常，请稍后重试"), messages)
            assertEquals(ShowerHoldState.NONE, repository.holdState.value)
            messageJob.cancel()
        }

    @Test
    fun refresh_concurrentCalls_coalesceHoldRequest() =
        runTest {
            repository.refreshHoldResult = Result.success(ShowerHoldState.NONE)
            repository.refreshGate = CompletableDeferred()
            viewModel.refresh()
            viewModel.refresh()
            repository.refreshGate?.complete(Unit)
            advanceUntilIdle()
            assertEquals(1, repository.calls.count { it == "refreshHold" })
        }

    @Test
    fun toggleHold_reentrantCall_skipsSecondRound() =
        runTest {
            val messageJob = collectMessages(this)
            repository.refreshHoldResult = Result.success(ShowerHoldState.NONE)
            repository.setHoldResult = Result.success(ShowerHoldState.PENDING)
            repository.refreshGate = CompletableDeferred()
            viewModel.toggleHold()
            viewModel.toggleHold()
            repository.refreshGate?.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf("refreshHold", "setHold"), repository.calls)
            assertEquals(listOf("已预约今晚延长服务，将在触发窗内生效"), messages)
            messageJob.cancel()
        }

    private val messages = mutableListOf<String>()

    private fun collectMessages(scope: CoroutineScope): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            messageBus.asFlow().collect { message -> messages += message }
        }

    private class FakeShowerRepository : ShowerRepository {
        override val holdState = MutableStateFlow(ShowerHoldState.NONE)
        var refreshHoldResult: Result<ShowerHoldState> = Result.success(ShowerHoldState.NONE)
        var setHoldResult: Result<ShowerHoldState> = Result.success(ShowerHoldState.PENDING)
        var resumePowerResult: Result<ShowerResumeOutcome> =
            Result.success(
                ShowerResumeOutcome.RESUMED,
            )

        var refreshGate: CompletableDeferred<Unit>? = null
        val calls = mutableListOf<String>()

        override val credentials: MutableStateFlow<ShowerCredentials> =
            MutableStateFlow(ShowerCredentials())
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

        override suspend fun refreshHoldStatus(): Result<ShowerHoldState> {
            calls += "refreshHold"
            refreshGate?.await()
            return refreshHoldResult.onSuccess { holdState.value = it }
        }

        override suspend fun setHold(): Result<ShowerHoldState> {
            calls += "setHold"
            return setHoldResult.onSuccess { holdState.value = it }
        }

        override suspend fun resumePower(): Result<ShowerResumeOutcome> {
            calls += "resumePower"
            return resumePowerResult.onSuccess { holdState.value = ShowerHoldState.NONE }
        }

        override fun setAppForeground(foreground: Boolean) = Unit

        override fun onDefaultNetworkChanged() = Unit

        override fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>> =
            CompletableDeferred(Result.success(Unit))

        override suspend fun awaitLiveBootstrap(
            waiter: CompletableDeferred<Result<Unit>>,
        ): Result<Unit> = waiter.await()

        override suspend fun reconcileLiveState(): Result<Unit> = Result.success(Unit)

        override fun setLiveSessionEnsureHandler(handler: () -> Unit) = Unit

        override fun setLiveRefreshInFlight(inFlight: Boolean) = Unit

        override fun applyLiveRefreshOutcome(result: Result<Unit>) = Unit
    }

    private class FakeShowerAuthRepository : ShowerAuthRepository {
        override val session: MutableStateFlow<ShowerAuthSession> =
            MutableStateFlow(
                ShowerAuthSession(
                    accessToken = "token",
                    refreshToken = "refresh",
                    username = "ryan",
                    name = "Ryan",
                ),
            )
        override val messages: MutableSharedFlow<String> = MutableSharedFlow()

        override fun beginAuthorization(): Result<String> =
            Result.success("https://auth.ryanliu.cn/login/oauth/authorize")

        override fun handleAuthorizationRedirect(uri: String) = Unit

        override suspend fun logout() = Unit
    }
}
