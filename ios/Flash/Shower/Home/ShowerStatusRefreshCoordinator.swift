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
            guard let self else { return .success(()) }
            return await self.runRefresh()
        }
    }

    private func runRefresh() async -> Result<Void, Error> {
        do {
            return try await OperationTrace.run(logger: logger, action: "shower-refresh") {
                let outcome = await self.executeRefresh()
                switch outcome {
                case .success:
                    OperationTrace.success(self.logger, "shower refresh completed")
                case .failure(let error):
                    OperationTrace.failure(self.logger, error, "shower refresh failed")
                }
                return outcome
            }
        } catch {
            return .failure(error)
        }
    }

    /// 健康会话下拉取权威快照核对；仅未健康时才重连引导。
    private func executeRefresh() async -> Result<Void, Error> {
        if isLiveHealthy() {
            return await repository.reconcileLiveState()
        }
        let result = await awaitBootstrapWithInFlight {
            self.repository.beginLiveBootstrap()
        }
        if case .failure(let error) = result {
            if error is CancellationError {
                return .failure(error)
            }
            // WSS 引导失败由 ShowerLiveDataSource 的退避任务负责重连，执行器不再重复重试。
            return .failure(ShowerLiveBootstrapDeferredError(cause: error))
        }
        return result
    }

    private func isLiveHealthy() -> Bool {
        repository.hasCompletedLiveRefresh.value
            && !repository.liveRefreshFailed.value
            && repository.isLiveSocketConnected.value
    }

    private func awaitBootstrapWithInFlight(
        _ beginWaiter: @escaping () -> ShowerBootstrapWaiter
    ) async -> Result<Void, Error> {
        repository.setLiveRefreshInFlight(true)
        repository.applyLiveRefreshOutcome(.success(()))
        await Task.yield()
        try? await Task.sleep(nanoseconds: 1_000_000)
        defer { repository.setLiveRefreshInFlight(false) }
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
            // 失败信息由状态槽承载（加载失败文案），不再走 Toast 通道。
            repository.applyLiveRefreshOutcome(result)
        }
        return result
    }
}

/// 引导失败终态：WSS 建连重试由实时数据源独占，避免与执行器重试竞争。
private struct ShowerLiveBootstrapDeferredError: Error {
    let cause: Error
}