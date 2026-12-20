import Foundation

/// 浴室状态 WSS 会话协调：刷新经统一执行器单飞；引导等待者的创建由互斥锁串行。
final class ShowerStatusRefreshCoordinator: @unchecked Sendable {
    private let logger = FlashLogger(name: "ShowerStatusRefreshCoordinator")
    private let repository: ShowerRepository
    private let executor: RefreshExecutor
    private let bootstrapMutex = ShowerAsyncMutex()

    init(repository: ShowerRepository, networkWatcher: NetworkWatcher) {
        self.repository = repository
        self.executor = RefreshExecutor(networkWatcher: networkWatcher, logger: logger)
        repository.setLiveSessionEnsureHandler { [weak self] in
            Task { @MainActor [weak self] in
                _ = await self?.refresh()
            }
        }
    }

    /// 主页刷新入口：下拉/回前台/网络恢复统一走本方法。
    func refresh() async -> Result<Void, Error> {
        await executor.run(reason: "shower") { [weak self] _ in
            guard let self else { return RefreshAttemptResult(result: .success(())) }
            return await self.runRefresh()
        }
    }

    private func runRefresh() async -> RefreshAttemptResult {
        do {
            return try await OperationTrace.run(logger: logger, action: "shower-refresh") {
                let outcome = try await self.executeRefresh()
                switch outcome.result {
                case .success:
                    OperationTrace.success(self.logger, "shower refresh completed")
                case .failure(let error):
                    OperationTrace.failure(self.logger, error, "shower refresh failed")
                }
                return outcome
            }
        } catch is CancellationError {
            return RefreshAttemptResult(result: .failure(CancellationError()), retryable: false)
        } catch {
            return RefreshAttemptResult(result: .failure(error))
        }
    }

    /// 健康会话下拉取权威快照核对（允许执行器按传输失败重试）；不健康时进入 WSS 引导（不重试）。
    private func executeRefresh() async throws -> RefreshAttemptResult {
        if isLiveHealthy() {
            return RefreshAttemptResult(result: await repository.reconcileLiveState())
        }
        let result = await awaitBootstrapWithInFlight {
            self.repository.beginLiveBootstrap()
        }
        if case .failure(let error) = result, error is CancellationError {
            throw error
        }
        // WSS 连接生命周期、超时与退避重连由 ShowerLiveDataSource 独占；执行器不重复引导。
        return RefreshAttemptResult(result: result, retryable: false)
    }

    private func isLiveHealthy() -> Bool {
        let state = repository.liveState.value
        return state.hasCompletedLiveRefresh
            && !state.liveRefreshFailed
            && state.isSocketConnected
    }

    private func awaitBootstrapWithInFlight(
        _ beginWaiter: @escaping () -> ShowerBootstrapWaiter
    ) async -> Result<Void, Error> {
        repository.beginLiveRefresh()
        defer { repository.endLiveRefresh() }
        await Task.yield()
        try? await Task.sleep(nanoseconds: 1_000_000)
        let waiter: ShowerBootstrapWaiter
        do {
            waiter = try await bootstrapMutex.withLock {
                beginWaiter()
            }
        } catch {
            return .failure(error)
        }
        let result = await repository.awaitLiveBootstrap(waiter)
        if case .failure(let error) = result {
            OperationTrace.failure(logger, error, "浴室会话引导失败")
        }
        return result
    }
}