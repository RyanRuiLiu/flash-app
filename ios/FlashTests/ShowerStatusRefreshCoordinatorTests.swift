import XCTest
@testable import Flash

/// 浴室刷新单飞回归测试：健康会话走快照核对、传输失败重试不置失败标志、并发引导合并。
@MainActor
final class ShowerStatusRefreshCoordinatorTests: XCTestCase {
    private func makeHealthyRepository() -> ShowerFakeRepository {
        let repository = ShowerFakeRepository()
        repository.setHasCompletedLiveRefresh(true)
        repository.setLiveSocketConnected(true)
        repository.setLiveRefreshFailed(false)
        return repository
    }

    func testHealthySession_reconcilesWithoutBootstrap() async {
        let repository = makeHealthyRepository()
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )

        let result = await coordinator.refresh()

        guard case .success = result else {
            XCTFail("expected success")
            return
        }
        XCTAssertEqual(repository.reconcileCallCount, 1)
        XCTAssertEqual(repository.bootstrapCallCount, 0)
        XCTAssertFalse(repository.liveState.value.isLiveRefreshInFlight)
    }

    func testHealthySession_reconcileFailure_retriesWithoutMarkingLiveFailed() async {
        let repository = makeHealthyRepository()
        repository.reconcileResult = .failure(URLError(.cannotConnectToHost))
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )

        let result = await coordinator.refresh()

        guard case .failure = result else {
            XCTFail("expected failure")
            return
        }
        XCTAssertEqual(repository.reconcileCallCount, 3)
        XCTAssertEqual(repository.bootstrapCallCount, 0)
        XCTAssertFalse(repository.liveState.value.liveRefreshFailed)
    }

    func testUnhealthySession_successfulBootstrapClearsInFlight() async {
        let repository = ShowerFakeRepository()
        repository.bootstrapResult = .success(())
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )

        let result = await coordinator.refresh()

        guard case .success = result else {
            XCTFail("expected success")
            return
        }
        XCTAssertEqual(repository.bootstrapCallCount, 1)
        XCTAssertEqual(repository.reconcileCallCount, 0)
        XCTAssertFalse(repository.liveState.value.isLiveRefreshInFlight)
        XCTAssertFalse(repository.liveState.value.liveRefreshFailed)
    }

    func testConcurrentRefreshes_mergeIntoSingleBootstrap() async {
        let repository = ShowerFakeRepository()
        let waiter = ShowerBootstrapWaiter()
        repository.beginLiveBootstrapHandler = { waiter }
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )

        let first = Task { await coordinator.refresh() }
        let started = await showerWaitUntil { repository.bootstrapCallCount == 1 }
        XCTAssertTrue(started)
        XCTAssertTrue(repository.liveState.value.isLiveRefreshInFlight)

        let second = Task { await coordinator.refresh() }
        try? await Task.sleep(nanoseconds: 60_000_000)
        waiter.complete(.success(()))

        let firstResult = await first.value
        let secondResult = await second.value
        guard case .success = firstResult else {
            XCTFail("expected first success")
            return
        }
        guard case .success = secondResult else {
            XCTFail("expected second success")
            return
        }
        XCTAssertEqual(repository.bootstrapCallCount, 1)
        XCTAssertEqual(repository.reconcileCallCount, 0)
        XCTAssertFalse(repository.liveState.value.isLiveRefreshInFlight)
    }

    func testFailedBootstrap_doesNotRetryAndClearsInFlight() async {
        let repository = ShowerFakeRepository()
        let failure = ShowerBusinessError("引导失败")
        repository.beginLiveBootstrapHandler = {
            repository.setLiveRefreshFailed(true)
            let waiter = ShowerBootstrapWaiter()
            waiter.complete(.failure(failure))
            return waiter
        }
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )

        let result = await coordinator.refresh()

        guard case .failure = result else {
            XCTFail("expected failure")
            return
        }
        // 建连重试由实时数据源独占，执行器不得再次触发引导；失败标志由数据源写入快照。
        XCTAssertEqual(repository.bootstrapCallCount, 1)
        XCTAssertEqual(repository.reconcileCallCount, 0)
        XCTAssertTrue(repository.liveState.value.liveRefreshFailed)
        XCTAssertFalse(repository.liveState.value.isLiveRefreshInFlight)
    }

    func testBootstrapTimeout_doesNotRetryInExecutor() async {
        let repository = ShowerFakeRepository()
        repository.beginLiveBootstrapHandler = {
            repository.setLiveRefreshFailed(true)
            let waiter = ShowerBootstrapWaiter()
            waiter.complete(.failure(ShowerTimeoutError()))
            return waiter
        }
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )

        let result = await coordinator.refresh()

        guard case .failure = result else {
            XCTFail("expected failure")
            return
        }
        XCTAssertEqual(repository.bootstrapCallCount, 1)
        XCTAssertFalse(repository.liveState.value.isLiveRefreshInFlight)
    }

    func testEnsureHandler_triggersRefresh() async {
        let repository = makeHealthyRepository()
        let coordinator = ShowerStatusRefreshCoordinator(
            repository: repository,
            networkWatcher: NetworkWatcher.shared
        )
        XCTAssertNotNil(repository.registeredEnsureHandler)

        repository.triggerRegisteredEnsureHandler()

        let refreshed = await showerWaitUntil { repository.reconcileCallCount == 1 }
        XCTAssertTrue(refreshed)
        XCTAssertNotNil(coordinator)
    }
}
