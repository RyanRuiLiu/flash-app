import XCTest
@testable import Flash

/// 浴室刷新单飞回归测试：健康会话走快照核对、传输失败重试不置失败标志、并发引导合并。
@MainActor
final class ShowerStatusRefreshCoordinatorTests: XCTestCase {
    private func makeHealthyRepository() -> ShowerFakeRepository {
        let repository = ShowerFakeRepository()
        repository.hasCompletedLiveRefresh.send(true)
        repository.isLiveSocketConnected.send(true)
        repository.liveRefreshFailed.send(false)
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
        XCTAssertFalse(repository.isLiveRefreshInFlight.value)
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
        XCTAssertFalse(repository.liveRefreshFailed.value)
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
        XCTAssertFalse(repository.isLiveRefreshInFlight.value)
        XCTAssertFalse(repository.liveRefreshFailed.value)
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
        XCTAssertTrue(repository.isLiveRefreshInFlight.value)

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
        XCTAssertFalse(repository.isLiveRefreshInFlight.value)
    }

    func testFailedBootstrap_marksFailureFlag() async {
        let repository = ShowerFakeRepository()
        let failure = ShowerBusinessError("引导失败")
        repository.beginLiveBootstrapHandler = {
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
        XCTAssertEqual(repository.bootstrapCallCount, 1)
        XCTAssertEqual(repository.reconcileCallCount, 0)
        XCTAssertTrue(repository.liveRefreshFailed.value)
        XCTAssertFalse(repository.isLiveRefreshInFlight.value)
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