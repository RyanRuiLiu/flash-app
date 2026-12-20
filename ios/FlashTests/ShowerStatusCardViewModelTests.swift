import XCTest
@testable import Flash

/// 浴室状态主页卡 ViewModel 回归：hold 切换方向、成功/失败文案、防重入与状态快照。
@MainActor
final class ShowerStatusCardViewModelTests: XCTestCase {
    private struct SUT {
        let repository: ShowerFakeRepository
        let auth: ShowerFakeAuthRepository
        let inbox: ShowerMessageInbox
        let coordinator: ShowerSessionCommandCoordinator
        let viewModel: ShowerStatusCardViewModel
    }

    private func makeSUT() -> SUT {
        let repository = ShowerFakeRepository()
        let auth = ShowerFakeAuthRepository()
        let messageBus = ShowerHomeMessageBus()
        let inbox = ShowerMessageInbox()
        inbox.observe(messageBus.publisher)
        let coordinator = ShowerSessionCommandCoordinator(
            repository: repository,
            authRepository: auth,
            messageBus: messageBus,
            assignConfirmTimeoutMs: 50
        )
        let refreshCoordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )
        let viewModel = ShowerStatusCardViewModel(
            repository: repository,
            commandCoordinator: coordinator,
            messageBus: messageBus,
            refreshCoordinator: refreshCoordinator
        )
        return SUT(
            repository: repository,
            auth: auth,
            inbox: inbox,
            coordinator: coordinator,
            viewModel: viewModel
        )
    }

    private func waitForMessages(_ sut: SUT, count: Int = 1) async -> Bool {
        await showerWaitUntil { sut.inbox.count >= count }
    }

    func testToggleHold_none_setsPendingAndPostsPendingMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.none)
        sut.repository.setHoldResult = .success(.pending)

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "setHold"])
        XCTAssertEqual(sut.inbox.messages, ["已预约今晚延长服务，将在触发窗内生效"])
        XCTAssertEqual(sut.repository.holdState.value, .pending)
    }

    func testToggleHold_none_setHoldReturnsArming_postsArmingMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.none)
        sut.repository.setHoldResult = .success(.arming)

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "setHold"])
        XCTAssertEqual(sut.inbox.messages, ["延长布防已写入，等待拨钟"])
        XCTAssertEqual(sut.repository.holdState.value, .arming)
    }

    func testToggleHold_none_setHoldReturnsApplied_postsAppliedMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.none)
        sut.repository.setHoldResult = .success(.applied)

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, ["已开启今晚延长服务"])
        XCTAssertEqual(sut.repository.holdState.value, .applied)
    }

    func testToggleHold_pending_resumesAndPostsCancelledMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.pending)
        sut.repository.holdState.send(.pending)
        sut.repository.resumePowerResult = .success(.cancelled)

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "resumePower"])
        XCTAssertEqual(sut.inbox.messages, ["已取消今晚延长服务（尚未生效）"])
        XCTAssertEqual(sut.repository.holdState.value, .none)
    }

    func testToggleHold_applied_resumesAndPostsResumedMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.applied)
        sut.repository.holdState.send(.applied)
        sut.repository.resumePowerResult = .success(.resumed)

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "resumePower"])
        XCTAssertEqual(sut.inbox.messages, ["已恢复常规电源计划"])
        XCTAssertEqual(sut.repository.holdState.value, .none)
    }

    func testToggleHold_arming_resumesAndNotHoldingPostsMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.arming)
        sut.repository.resumePowerResult = .success(.notHolding)

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "resumePower"])
        XCTAssertEqual(sut.inbox.messages, ["当前不在延长中"])
    }

    func testToggleHold_problemFailure_postsServerDetailAndKeepsState() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.applied)
        sut.repository.holdState.send(.applied)
        sut.repository.resumePowerResult = .failure(ShowerBusinessError("等对账补完后重试"))

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "resumePower"])
        XCTAssertEqual(sut.inbox.messages, ["等对账补完后重试"])
        XCTAssertEqual(sut.repository.holdState.value, .applied)
    }

    func testToggleHold_refreshFailure_postsFailureAndSkipsAction() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .failure(ShowerBusinessError("服务端原文"))

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold"])
        XCTAssertEqual(sut.inbox.messages, ["服务端原文"])
        XCTAssertEqual(sut.repository.holdState.value, .none)
    }

    func testToggleHold_actionFailure_postsNetworkMessage() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.none)
        sut.repository.setHoldResult = .failure(URLError(.timedOut))

        sut.viewModel.toggleHold()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "setHold"])
        XCTAssertEqual(sut.inbox.messages, ["网络异常，请稍后重试"])
        XCTAssertEqual(sut.repository.holdState.value, .none)
    }

    func testToggleHold_reentrantCall_skipsSecondRound() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.none)
        sut.repository.setHoldResult = .success(.pending)
        let gate = ShowerTestGate()
        sut.repository.refreshHoldGate = gate

        sut.viewModel.toggleHold()
        sut.viewModel.toggleHold()
        let started = await showerWaitUntil { sut.repository.holdCalls == ["refreshHold"] }
        XCTAssertTrue(started)
        gate.open()

        let posted = await waitForMessages(sut)
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.repository.holdCalls, ["refreshHold", "setHold"])
        XCTAssertEqual(sut.inbox.messages, ["已预约今晚延长服务，将在触发窗内生效"])
    }

    func testRefresh_pullsHoldStatusAndRunsCoordinatorBootstrap() async {
        let sut = makeSUT()
        sut.repository.refreshHoldResult = .success(.pending)

        sut.viewModel.refresh()

        let ran = await showerWaitUntil {
            sut.repository.holdCalls == ["refreshHold"] && sut.repository.bootstrapCallCount == 1
        }
        XCTAssertTrue(ran)
        XCTAssertEqual(sut.repository.reconcileCallCount, 0)
        let finished = await showerWaitUntil { sut.repository.liveState.value.isLiveRefreshInFlight == false }
        XCTAssertTrue(finished)
    }

    func testUiState_reflectsRepositoryAndCoordinatorChanges() async {
        let sut = makeSUT()
        let initial = await showerWaitUntil { sut.viewModel.uiState.phase == .loading }
        XCTAssertTrue(initial)

        let credentials = ShowerCredentials(
            pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")]
        )
        let doors = [ShowerDoor(doorNo: 1, state: "free")]
        sut.repository.setHasCompletedLiveRefresh(true)
        sut.repository.setDeviceOnline(true)
        sut.repository.setDoors(doors)
        sut.repository.setClockSkewSeconds(2.5)
        sut.repository.credentials.send(credentials)
        sut.repository.holdState.send(.pending)
        sut.coordinator.pendingDoorNos.send([1])
        sut.coordinator.waterPendingDoorNos.send([2])
        sut.coordinator.waterBoardStatuses.send([1: 0x01])

        let updated = await showerWaitUntil {
            let state = sut.viewModel.uiState
            return state.phase == .grid
                && state.doors == doors
                && state.credentials == credentials
                && state.clockSkewSeconds == 2.5
                && state.holdState == .pending
                && state.pendingDoorNos == [1]
                && state.waterPendingDoorNos == [2]
                && state.waterBoardStatuses == [1: 0x01]
        }
        XCTAssertTrue(updated)

        sut.repository.setLiveRefreshFailed(true)
        let failed = await showerWaitUntil {
            sut.viewModel.uiState.phase == .message("加载失败")
        }
        XCTAssertTrue(failed)
    }
}
