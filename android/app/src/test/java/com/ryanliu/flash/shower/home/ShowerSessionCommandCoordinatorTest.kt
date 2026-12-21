package com.ryanliu.flash.shower.home

import com.ryanliu.flash.shower.data.ShowerAuthRepository
import com.ryanliu.flash.shower.data.ShowerAuthSession
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerHoldState
import com.ryanliu.flash.shower.data.ShowerLiveState
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.data.ShowerResumeOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 分配命令编排回归：连续点击多个喷头时，已下发但实时帧尚未反映的学号不得被再次选中。
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ShowerSessionCommandCoordinatorTest {
    private val testDispatcher = StandardTestDispatcher()
    private val scope = CoroutineScope(testDispatcher + SupervisorJob())
    private val repository = FakeShowerRepository()
    private val authRepository = FakeShowerAuthRepository()
    private lateinit var coordinator: ShowerSessionCommandCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        coordinator =
            ShowerSessionCommandCoordinator(
                repository = repository,
                authRepository = authRepository,
                messageBus = ShowerHomeMessageBus(),
                scope = scope,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun assignSucceededBeforeFrameReflected_nextDoorPicksAnotherAccount() =
        runTest {
            givenCredentialPairs("A", "B")
            repository.setDoors(listOf(freeDoor(1), freeDoor(2)))

            coordinator.onDoorClick(freeDoor(1))
            runCurrent()
            // 分配已成功返回、推送帧尚未反映该格占用：此刻点别的喷头不得复用 A。
            coordinator.onDoorClick(freeDoor(2))
            advanceUntilIdle()

            assertEquals(listOf(1 to "A", 2 to "B"), repository.assignCalls)
            assertTrue(coordinator.pendingDoorNos.value.isEmpty())
        }

    @Test
    fun assignSucceeded_frameReflected_releasesReservation() =
        runTest {
            givenCredentialPairs("A", "B")
            repository.setDoors(listOf(freeDoor(1), freeDoor(2)))

            coordinator.onDoorClick(freeDoor(1))
            runCurrent()
            repository.setDoors(
                listOf(occupiedDoor(doorNo = 1, studentId = "A"), freeDoor(2)),
            )
            runCurrent()

            assertTrue(coordinator.pendingDoorNos.value.isEmpty())
        }

    @Test
    fun assignFailed_releasesAccountImmediately() =
        runTest {
            givenCredentialPairs("A", "B")
            repository.setDoors(listOf(freeDoor(1), freeDoor(2)))
            repository.assignResult = Result.failure(IllegalStateException("分配失败"))

            coordinator.onDoorClick(freeDoor(1))
            advanceUntilIdle()
            coordinator.onDoorClick(freeDoor(2))
            advanceUntilIdle()

            assertEquals(listOf(1 to "A", 2 to "A"), repository.assignCalls)
        }

    @Test
    fun assignSucceeded_frameNeverArrives_releasesAfterTimeout() =
        runTest {
            givenCredentialPairs("A", "B")
            repository.setDoors(listOf(freeDoor(1), freeDoor(2)))

            coordinator.onDoorClick(freeDoor(1))
            runCurrent()
            advanceTimeBy(ASSIGN_CONFIRM_TIMEOUT_MS + 1)
            runCurrent()

            assertTrue(coordinator.pendingDoorNos.value.isEmpty())
        }

    @Test
    fun assignSucceeded_frameNeverArrives_timeoutLetsNextDoorReuseAccount() =
        runTest {
            givenCredentialPairs("A")
            repository.setDoors(listOf(freeDoor(1), freeDoor(2)))

            coordinator.onDoorClick(freeDoor(1))
            runCurrent()
            advanceTimeBy(ASSIGN_CONFIRM_TIMEOUT_MS + 1)
            runCurrent()
            coordinator.onDoorClick(freeDoor(2))
            advanceUntilIdle()

            assertEquals(listOf(1 to "A", 2 to "A"), repository.assignCalls)
        }

    @Test
    fun assignPending_sameDoorReclickIgnored() =
        runTest {
            givenCredentialPairs("A", "B")
            repository.setDoors(listOf(freeDoor(1), freeDoor(2)))
            repository.assignGate = CompletableDeferred()

            coordinator.onDoorClick(freeDoor(1))
            coordinator.onDoorClick(freeDoor(1))
            repository.assignGate?.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf(1 to "A"), repository.assignCalls)
        }

    @Test
    fun loggedOut_doesNotAssign() =
        runTest {
            givenCredentialPairs("A")
            authRepository.session.value = ShowerAuthSession()
            repository.setDoors(listOf(freeDoor(1)))

            coordinator.onDoorClick(freeDoor(1))
            advanceUntilIdle()

            assertTrue(repository.assignCalls.isEmpty())
        }

    @Test
    fun clickOtherPausedDoor_releaseCalled() =
        runTest {
            givenCredentialPairs("A")
            val other = ShowerDoor(doorNo = 1, state = "paused", certno = "9999")
            repository.setDoors(listOf(other))

            coordinator.onDoorClick(other)
            advanceUntilIdle()

            assertEquals(listOf(1), repository.releaseCalls)
            assertTrue(repository.assignCalls.isEmpty())
            assertTrue(repository.settleCalls.isEmpty())
            assertTrue(coordinator.pendingDoorNos.value.isEmpty())
        }

    @Test
    fun clickOwnPausedDoor_settlesInsteadOfRelease() =
        runTest {
            givenCredentialPairs("A")
            val mine = ShowerDoor(doorNo = 1, state = "paused", certno = "A")
            repository.setDoors(listOf(mine))

            coordinator.onDoorClick(mine)
            advanceUntilIdle()

            assertEquals(listOf("A"), repository.settleCalls.map { it.studentId })
            assertTrue(repository.releaseCalls.isEmpty())
        }

    @Test
    fun clickOtherBathingDoor_doesNotRelease() =
        runTest {
            givenCredentialPairs("A")
            val other = ShowerDoor(doorNo = 1, state = "bathing", certno = "9999")
            repository.setDoors(listOf(other))

            coordinator.onDoorClick(other)
            advanceUntilIdle()

            assertTrue(repository.releaseCalls.isEmpty())
        }

    @Test
    fun releasePending_sameDoorReclickIgnored() =
        runTest {
            givenCredentialPairs("A")
            val other = ShowerDoor(doorNo = 1, state = "waiting", certno = "9999")
            repository.setDoors(listOf(other))
            repository.releaseGate = CompletableDeferred()

            coordinator.onDoorClick(other)
            runCurrent()
            assertTrue(1 in coordinator.pendingDoorNos.value)
            coordinator.onDoorClick(other)
            repository.releaseGate?.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf(1), repository.releaseCalls)
        }

    private fun givenCredentialPairs(vararg studentIds: String) {
        repository.credentials.value =
            ShowerCredentials(
                pairs = studentIds.map { studentId -> ShowerCredentialPair(studentId, "123456") },
            )
        repository.setDeviceOnline(true)
    }

    private fun freeDoor(doorNo: Int): ShowerDoor = ShowerDoor(doorNo = doorNo, state = "free")

    private fun occupiedDoor(
        doorNo: Int,
        studentId: String,
    ): ShowerDoor = ShowerDoor(doorNo = doorNo, state = "waiting", certno = studentId)

    /** 命令结果可编程、喷头列表可控的仓库替身；分配调用按顺序记录。 */
    private class FakeShowerRepository : ShowerRepository {
        override val credentials = MutableStateFlow(ShowerCredentials())
        override val liveState = MutableStateFlow(ShowerLiveState())

        fun setDoors(value: List<ShowerDoor>) {
            liveState.value = liveState.value.copy(doors = value)
        }

        fun setDeviceOnline(value: Boolean) {
            liveState.value = liveState.value.copy(deviceOnline = value)
        }

        override val holdState = MutableStateFlow(ShowerHoldState.NONE)

        var assignResult: Result<String> = Result.success("")
        var assignGate: CompletableDeferred<Unit>? = null
        val assignCalls = mutableListOf<Pair<Int, String>>()
        val settleCalls = mutableListOf<ShowerCredentialPair>()
        var releaseResult: Result<String> = Result.success("")
        var releaseGate: CompletableDeferred<Unit>? = null
        val releaseCalls = mutableListOf<Int>()

        override suspend fun saveCredentials(credentials: ShowerCredentials) = Unit

        override suspend fun assignDoor(
            doorId: Int,
            pair: ShowerCredentialPair,
        ): Result<String> {
            assignGate?.await()
            assignCalls += doorId to pair.studentId
            return assignResult
        }

        override suspend fun settleDoor(pair: ShowerCredentialPair): Result<String> {
            settleCalls += pair
            return Result.success("")
        }

        override suspend fun releaseDoor(doorNo: Int): Result<String> {
            releaseGate?.await()
            releaseCalls += doorNo
            return releaseResult
        }

        override suspend fun waterOpen(doorNo: Int): Result<Unit> = Result.success(Unit)

        override suspend fun waterClose(doorNo: Int): Result<Unit> = Result.success(Unit)

        override suspend fun waterDoorStatuses(): Result<Map<Int, Int>> = Result.success(emptyMap())

        override suspend fun refreshHoldStatus(): Result<ShowerHoldState> =
            Result.success(ShowerHoldState.NONE)

        override suspend fun setHold(): Result<ShowerHoldState> =
            Result.success(ShowerHoldState.PENDING)

        override suspend fun resumePower(): Result<ShowerResumeOutcome> =
            Result.success(ShowerResumeOutcome.RESUMED)

        override fun setAppForeground(foreground: Boolean) = Unit

        override fun onDefaultNetworkChanged() = Unit

        override fun beginLiveBootstrap(): CompletableDeferred<Result<Unit>> =
            CompletableDeferred(Result.success(Unit))

        override suspend fun awaitLiveBootstrap(
            waiter: CompletableDeferred<Result<Unit>>,
        ): Result<Unit> = waiter.await()

        override suspend fun reconcileLiveState(): Result<Unit> = Result.success(Unit)

        override fun setLiveSessionEnsureHandler(handler: () -> Unit) = Unit

        override fun beginLiveRefresh() {
            liveState.value =
                liveState.value.copy(isLiveRefreshInFlight = true, liveRefreshFailed = false)
        }

        override fun endLiveRefresh() {
            liveState.value = liveState.value.copy(isLiveRefreshInFlight = false)
        }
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

    private companion object {
        /** 与协调器内的确认等待上限对齐（该常量在实现里私有）。 */
        const val ASSIGN_CONFIRM_TIMEOUT_MS = 5_000L
    }
}
