import XCTest
@testable import Flash

private enum FakeWaterCardError: Error {
    case unimplemented
}

private final class FakeWaterCardWaterRepository: PenguinLifeWaterRepository {
    var snapshot: PenguinLifeWaterOrdersSnapshot?
    var refreshResult: Result<PenguinLifeWaterOrdersSnapshot, Error> = .failure(FakeWaterCardError.unimplemented)
    private(set) var resetCalls = 0
    private(set) var clearCalls = 0

    var ordersSnapshot: PenguinLifeWaterOrdersSnapshot? { snapshot }

    func refreshWaterOrders() async throws -> PenguinLifeWaterOrdersSnapshot {
        let value = try refreshResult.get()
        snapshot = value
        return value
    }

    func clearCaches() async {
        clearCalls += 1
        snapshot = nil
    }

    func resetOrdersSnapshot() {
        resetCalls += 1
        snapshot = nil
    }
}

private final class GatedWaterCardWaterRepository: PenguinLifeWaterRepository {
    var snapshot: PenguinLifeWaterOrdersSnapshot?
    private(set) var refreshStarted = false
    private(set) var resetCalls = 0
    private var continuation: CheckedContinuation<PenguinLifeWaterOrdersSnapshot, Error>?

    var ordersSnapshot: PenguinLifeWaterOrdersSnapshot? { snapshot }

    func refreshWaterOrders() async throws -> PenguinLifeWaterOrdersSnapshot {
        refreshStarted = true
        return try await withCheckedThrowingContinuation { continuation in
            self.continuation = continuation
        }
    }

    func complete(_ value: PenguinLifeWaterOrdersSnapshot) {
        continuation?.resume(returning: value)
        continuation = nil
    }

    func clearCaches() async {
        snapshot = nil
    }

    func resetOrdersSnapshot() {
        resetCalls += 1
        snapshot = nil
    }
}

@MainActor
final class PenguinLifeWaterCardViewModelTests: XCTestCase {
    private let suiteName = "PenguinLifeWaterCardViewModelTests"

    override func tearDown() {
        UserDefaults(suiteName: suiteName)?.removePersistentDomain(forName: suiteName)
        super.tearDown()
    }

    private func makeSnapshot() -> PenguinLifeWaterOrdersSnapshot {
        let zone = TimeZone.current
        let now = Date()
        let boundaries = PenguinLifeWaterDayBoundaries(now: now, timeZone: zone)
        let orders = [
            PenguinLifeWaterIncludedOrder(
                createTime: boundaries.todayStart.addingTimeInterval(3600),
                volumeMl: 300,
                amountYuan: Decimal(string: "0.50")!,
                machineName: "机器",
                goodsId: "1100953319"
            ),
            PenguinLifeWaterIncludedOrder(
                createTime: boundaries.todayStart.addingTimeInterval(7200),
                volumeMl: 100,
                amountYuan: Decimal(string: "0.20")!,
                machineName: "机器",
                goodsId: "1100953318"
            ),
        ]
        return PenguinLifeWaterOrdersSnapshot(orders: orders, boundaries: boundaries)
    }

    private func waitUntil(
        timeout: TimeInterval = 3,
        _ condition: @escaping @MainActor () -> Bool
    ) async {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if condition() { return }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("condition not met within \(timeout)s")
    }

    func testFilterCycleRecomputesStatsAndPersists() async {
        let preferences = makeTestPreferences(suiteName)
        let filterStore = PenguinLifeWaterFilterStore(preferences: preferences)
        let repository = FakeWaterCardWaterRepository()
        repository.snapshot = makeSnapshot()
        let holder = PenguinLifeSessionHolder()
        let viewModel = PenguinLifeWaterCardViewModel(
            waterRepository: repository,
            sessionHolder: holder,
            filterStore: filterStore,
            networkWatcher: NetworkWatcher()
        )

        XCTAssertEqual(viewModel.uiState.filterLabel, "全部")
        XCTAssertEqual(viewModel.uiState.stats?.today.orderCount, 2)
        XCTAssertEqual(viewModel.uiState.stats?.today.volumeMl, 400)
        XCTAssertEqual(viewModel.uiState.stats?.today.amountYuan, Decimal(string: "0.70"))

        viewModel.cycleFilter()
        XCTAssertEqual(viewModel.uiState.filterLabel, "28-2右")
        XCTAssertEqual(viewModel.uiState.stats?.today.orderCount, 1)
        XCTAssertEqual(viewModel.uiState.stats?.today.volumeMl, 300)
        await waitUntil { filterStore.filterGoodsId == "1100953319" }

        let restoredViewModel = PenguinLifeWaterCardViewModel(
            waterRepository: repository,
            sessionHolder: holder,
            filterStore: filterStore,
            networkWatcher: NetworkWatcher()
        )
        XCTAssertEqual(restoredViewModel.uiState.filterLabel, "28-2右")
        XCTAssertEqual(restoredViewModel.uiState.stats?.today.volumeMl, 300)

        restoredViewModel.cycleFilter()
        XCTAssertEqual(restoredViewModel.uiState.filterLabel, "28-2中")
        XCTAssertEqual(restoredViewModel.uiState.stats?.today.volumeMl, 100)
        await waitUntil { filterStore.filterGoodsId == "1100953318" }

        restoredViewModel.cycleFilter()
        XCTAssertEqual(restoredViewModel.uiState.filterLabel, "全部")
        XCTAssertEqual(restoredViewModel.uiState.stats?.today.volumeMl, 400)
        await waitUntil { filterStore.filterGoodsId == nil }
    }

    func testLogoutResetsSnapshotAndDisplayedStats() async {
        let preferences = makeTestPreferences(suiteName)
        let filterStore = PenguinLifeWaterFilterStore(preferences: preferences)
        let repository = FakeWaterCardWaterRepository()
        repository.snapshot = makeSnapshot()
        let holder = PenguinLifeSessionHolder()
        let viewModel = PenguinLifeWaterCardViewModel(
            waterRepository: repository,
            sessionHolder: holder,
            filterStore: filterStore,
            networkWatcher: NetworkWatcher()
        )
        XCTAssertNotNil(viewModel.uiState.stats)
        XCTAssertEqual(viewModel.uiState.isLoggedIn, false)

        holder.set(PenguinLifeSession())
        await waitUntil { viewModel.uiState.stats == nil }
        XCTAssertGreaterThanOrEqual(repository.resetCalls, 1)
    }

    func testLogoutDuringRefreshDiscardsLateResult() async {
        let preferences = makeTestPreferences(suiteName)
        let filterStore = PenguinLifeWaterFilterStore(preferences: preferences)
        let repository = GatedWaterCardWaterRepository()
        let holder = PenguinLifeSessionHolder()
        let viewModel = PenguinLifeWaterCardViewModel(
            waterRepository: repository,
            sessionHolder: holder,
            filterStore: filterStore,
            networkWatcher: NetworkWatcher()
        )
        holder.set(PenguinLifeSession(token: "token-1", phone: "13800000000"))
        await waitUntil { viewModel.uiState.isLoggedIn }
        viewModel.refreshOnEntry(reason: "test")
        await waitUntil { repository.refreshStarted }
        holder.set(PenguinLifeSession())
        await waitUntil { !viewModel.uiState.isLoggedIn && viewModel.uiState.stats == nil }

        repository.complete(makeSnapshot())
        try? await Task.sleep(nanoseconds: 80_000_000)

        XCTAssertFalse(viewModel.uiState.isLoggedIn)
        XCTAssertNil(viewModel.uiState.stats)
        XCTAssertNil(repository.ordersSnapshot)
    }

    func testStaleFilterPrefFallsBackToAllLabel() {
        let preferences = makeTestPreferences(suiteName)
        preferences.set("stale-goods-id", forKey: "water_stats_filter_goods_id")
        let filterStore = PenguinLifeWaterFilterStore(preferences: preferences)
        XCTAssertEqual(filterStore.filterGoodsId, "stale-goods-id")
        let repository = FakeWaterCardWaterRepository()
        repository.snapshot = makeSnapshot()
        let viewModel = PenguinLifeWaterCardViewModel(
            waterRepository: repository,
            sessionHolder: PenguinLifeSessionHolder(),
            filterStore: filterStore,
            networkWatcher: NetworkWatcher()
        )
        XCTAssertEqual(viewModel.uiState.filterLabel, "全部")
        XCTAssertEqual(viewModel.uiState.stats?.today.orderCount, 0)
    }
}