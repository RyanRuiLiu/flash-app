import Combine
import Foundation

/// 喝水记录卡固定文案。
enum PenguinLifeWaterCardCopy {
    static let filterAllLabel = "全部"
}

/// 喝水记录卡刷新状态。
private struct PenguinLifeWaterRefreshState: Equatable {
    var isLoading: Bool = false
    var hasCompletedRefresh: Bool = false
    var refreshFailed: Bool = false
}

/// 喝水记录卡界面状态；stats 由快照与当前筛选即时推导。
struct PenguinLifeWaterCardUiState: Equatable {
    var isLoggedIn: Bool = false
    var filterLabel: String = PenguinLifeWaterCardCopy.filterAllLabel
    var stats: PenguinLifeWaterHomeStats?
    var isLoading: Bool = false
    var hasCompletedRefresh: Bool = false
    var refreshFailed: Bool = false
}

/// 喝水记录卡：进入首页刷新一次（登录态）；筛选切换只在本地重算，不重新请求；
/// 网络未就绪时静默等待后自动发起。
@MainActor
final class PenguinLifeWaterCardViewModel: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeWaterCardViewModel")
    private let waterRepository: PenguinLifeWaterRepository
    private let sessionHolder: PenguinLifeSessionHolder
    private let filterStore: PenguinLifeWaterFilterStore
    private let refreshExecutor: RefreshExecutor
    private var sessionObserverId: UUID?

    /// 筛选循环设备清单（开发期配置；不含 28-2左）。
    private let filterDevices: [PenguinLifeDevice] = PenguinLifeWaterFilterDevices.all
    private var filterGoodsId: String?
    private var refreshState = PenguinLifeWaterRefreshState()
    private var sessionGeneration = 0

    @Published private(set) var uiState: PenguinLifeWaterCardUiState

    init(
        waterRepository: PenguinLifeWaterRepository,
        sessionHolder: PenguinLifeSessionHolder,
        filterStore: PenguinLifeWaterFilterStore,
        networkWatcher: NetworkWatcher
    ) {
        self.waterRepository = waterRepository
        self.sessionHolder = sessionHolder
        self.filterStore = filterStore
        self.refreshExecutor = RefreshExecutor(networkWatcher: networkWatcher, logger: logger)
        self.filterGoodsId = filterStore.filterGoodsId
        self.uiState = PenguinLifeWaterCardUiState()
        publishUiState()
        // 冷启动已登录时触发首刷（对应 Android 会话流首条发射）。
        if sessionHolder.session.isLoggedIn {
            refresh(reason: "login")
        }
        sessionObserverId = sessionHolder.addObserver { [weak self] session in
            Task { @MainActor [weak self] in
                self?.handleSessionChange(session)
            }
        }
    }

    private func handleSessionChange(_ session: PenguinLifeSession) {
        let wasLoggedIn = uiState.isLoggedIn
        let loggedIn = session.isLoggedIn
        sessionGeneration += 1
        if !wasLoggedIn && loggedIn {
            refresh(reason: "login")
        }
        if !loggedIn {
            refreshState = PenguinLifeWaterRefreshState(isLoading: refreshState.isLoading)
            waterRepository.resetOrdersSnapshot()
        }
        publishUiState()
    }

    /// 点击卡片循环设备筛选（筛选清单反向：全部 → 右 → 中 → 全部）。
    func cycleFilter() {
        let next = nextWaterFilterGoodsId(current: filterGoodsId, devices: filterDevices)
        filterGoodsId = next
        publishUiState()
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "water-filter-cycle") {
                    await self.filterStore.setFilterGoodsId(next)
                    OperationTrace.success(
                        self.logger,
                        "water filter changed to \(next ?? PenguinLifeWaterCardCopy.filterAllLabel)"
                    )
                }
            } catch {
                // 错误已在操作内记录。
            }
        }
    }

    /// 回前台 / 下拉刷新（登录态）；reason 进入刷新执行器日志。
    func refreshOnEntry(reason: String = "entry") {
        guard sessionHolder.session.isLoggedIn else { return }
        refresh(reason: reason)
    }

    /// 等待本次刷新执行器结束（下拉刷新等待其完成）。
    func refreshAwait(reason: String = "entry") async {
        guard sessionHolder.session.isLoggedIn else { return }
        let scope = sessionGeneration
        _ = await refreshExecutor.run(scope: scope, reason: reason) { [weak self] _ in
            guard let self else { return .success(()) }
            return await self.refreshOnce()
        }
    }

    private func refresh(reason: String) {
        Task { [weak self] in
            await self?.refreshAwait(reason: reason)
        }
    }

    private func isCurrentSession(generation: Int, token: String) -> Bool {
        generation == sessionGeneration
            && sessionHolder.session.isLoggedIn
            && sessionHolder.session.token == token
    }

    private func refreshOnce() async -> Result<Void, Error> {
        let generation = sessionGeneration
        let token = sessionHolder.session.token
        guard isCurrentSession(generation: generation, token: token) else {
            return .failure(CancellationError())
        }
        let holder = sessionHolder
        let isCurrent: () -> Bool = {
            let current = holder.session
            return current.isLoggedIn && current.token == token
        }
        do {
            try await OperationTrace.run(logger: logger, action: "water-stats-refresh") {
                refreshState = PenguinLifeWaterRefreshState(isLoading: true)
                publishUiState()
                do {
                    _ = try await waterRepository.refreshWaterOrders(isCurrent: isCurrent)
                    guard isCurrentSession(generation: generation, token: token) else {
                        throw CancellationError()
                    }
                    refreshState = PenguinLifeWaterRefreshState(hasCompletedRefresh: true)
                    publishUiState()
                    OperationTrace.success(logger, "water stats refreshed")
                } catch let error as CancellationError {
                    if isCurrentSession(generation: generation, token: token),
                       refreshState.isLoading {
                        refreshState.isLoading = false
                        publishUiState()
                    }
                    throw error
                } catch {
                    guard isCurrentSession(generation: generation, token: token) else {
                        throw CancellationError()
                    }
                    // 失败清旧快照：卡片以「—」呈现，不保留过期统计。
                    waterRepository.resetOrdersSnapshot()
                    refreshState = PenguinLifeWaterRefreshState(
                        hasCompletedRefresh: true,
                        refreshFailed: true
                    )
                    publishUiState()
                    OperationTrace.failure(logger, error, "water stats refresh failed")
                    throw error
                }
            }
            return .success(())
        } catch {
            if generation == sessionGeneration, refreshState.isLoading {
                refreshState.isLoading = false
                publishUiState()
            }
            return .failure(error)
        }
    }

    private func publishUiState() {
        let snapshot = waterRepository.ordersSnapshot
        let stats = snapshot.map { item in
            aggregateWaterStats(
                orders: filterGoodsId == nil
                    ? item.orders
                    : item.orders.filter { order in order.goodsId == filterGoodsId },
                boundaries: item.boundaries
            )
        }
        uiState = PenguinLifeWaterCardUiState(
            isLoggedIn: sessionHolder.session.isLoggedIn,
            filterLabel: waterFilterLabel(filterGoodsId),
            stats: stats,
            isLoading: refreshState.isLoading,
            hasCompletedRefresh: refreshState.hasCompletedRefresh,
            refreshFailed: refreshState.refreshFailed
        )
    }

    private func waterFilterLabel(_ filterGoodsId: String?) -> String {
        filterDevices.first { device in device.goodsId == filterGoodsId }?.name
            ?? PenguinLifeWaterCardCopy.filterAllLabel
    }
}