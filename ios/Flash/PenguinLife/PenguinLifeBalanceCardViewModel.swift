import Combine
import Foundation

/// 账户余额卡片界面状态。
struct PenguinLifeBalanceCardUiState: Equatable {
    var isLoggedIn: Bool = false
    var balance: PenguinLifeBalanceSnapshot?
    var isLoading: Bool = false
    var hasCompletedRefresh: Bool = false
    var refreshFailed: Bool = false
}

/// 账户余额卡片：进入首页刷新一次（登录态）；网络未就绪时静默等待后自动发起。
@MainActor
final class PenguinLifeBalanceCardViewModel: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeBalanceCardViewModel")
    private let balanceRepository: PenguinLifeBalanceRepository
    private let sessionHolder: PenguinLifeSessionHolder
    private let refreshExecutor: RefreshExecutor
    private var sessionObserverId: UUID?
    private var sessionGeneration = 0

    @Published private(set) var uiState: PenguinLifeBalanceCardUiState

    init(
        balanceRepository: PenguinLifeBalanceRepository,
        sessionHolder: PenguinLifeSessionHolder,
        networkWatcher: NetworkWatcher
    ) {
        self.balanceRepository = balanceRepository
        self.sessionHolder = sessionHolder
        self.refreshExecutor = RefreshExecutor(networkWatcher: networkWatcher, logger: logger)
        self.uiState = PenguinLifeBalanceCardUiState(isLoggedIn: sessionHolder.session.isLoggedIn)
        sessionObserverId = sessionHolder.addObserver { [weak self] session in
            Task { @MainActor [weak self] in
                self?.handleSessionChange(session)
            }
        }
    }

    private func handleSessionChange(_ session: PenguinLifeSession) {
        let wasLoggedIn = uiState.isLoggedIn
        sessionGeneration += 1
        uiState.isLoggedIn = session.isLoggedIn
        // 未登录 → 登录跃迁时刷新一次；退出登录时清展示。
        if !wasLoggedIn && session.isLoggedIn {
            refresh(reason: "login")
        }
        if !session.isLoggedIn {
            let isLoading = uiState.isLoading
            uiState = PenguinLifeBalanceCardUiState(isLoading: isLoading)
        }
    }

    /// 首页触发刷新（登录态）；reason 进入刷新执行器日志。
    func refreshOnEntry(reason: String = "entry") {
        guard uiState.isLoggedIn else { return }
        refresh(reason: reason)
    }

    /// 等待本次刷新执行器结束（下拉刷新等待其完成）。
    func refreshAwait(reason: String = "entry") async {
        guard uiState.isLoggedIn else { return }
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
        do {
            try await OperationTrace.run(logger: logger, action: "balance-refresh") {
                uiState.isLoading = true
                uiState.refreshFailed = false
                do {
                    let balance = try await balanceRepository.fetchBalance()
                    guard isCurrentSession(generation: generation, token: token) else {
                        throw CancellationError()
                    }
                    uiState.isLoading = false
                    uiState.hasCompletedRefresh = true
                    uiState.balance = balance
                    OperationTrace.success(logger, "balance refreshed")
                } catch let error as CancellationError {
                    if isCurrentSession(generation: generation, token: token) {
                        uiState.isLoading = false
                        uiState.hasCompletedRefresh = true
                    }
                    throw error
                } catch {
                    guard isCurrentSession(generation: generation, token: token) else {
                        throw CancellationError()
                    }
                    // 失败清旧余额：卡片以「—」呈现，不保留过期数据。
                    uiState.isLoading = false
                    uiState.hasCompletedRefresh = true
                    uiState.balance = nil
                    uiState.refreshFailed = true
                    OperationTrace.failure(logger, error, "balance refresh failed")
                    throw error
                }
            }
            return .success(())
        } catch {
            return .failure(error)
        }
    }
}