import Foundation

/// 网络感知的刷新执行器：每个刷新目标一个实例。
///
/// - 同一目标同时只执行一次，在途触发合并等待；
/// - 每次尝试绑定网络代次，代次变化立即放弃并在新网络上重跑；
/// - 传输类失败按退避重试，业务失败直接返回。
actor RefreshExecutor {
    private let networkWatcher: NetworkWatcher
    private let logger: FlashLogger
    private var sharedTask: Task<Result<Void, Error>, Never>?
    private var sharedScope: Int = 0
    private var taskToken: Int = 0

    init(networkWatcher: NetworkWatcher, logger: FlashLogger) {
        self.networkWatcher = networkWatcher
        self.logger = logger
    }

    func run(
        scope: Int = 0,
        reason: String,
        block: @escaping @Sendable (Int) async -> Result<Void, Error>
    ) async -> Result<Void, Error> {
        if let existing = sharedTask, sharedScope == scope {
            OperationTrace.event(
                logger: logger,
                action: "refresh-request",
                category: "network",
                outcome: nil,
                message: "refresh coalesced reason=\(reason) epoch=\(networkWatcher.currentEpoch())"
            )
            return await existing.value
        }
        let watcher = networkWatcher
        let log = logger
        taskToken += 1
        let token = taskToken
        let task = Task<Result<Void, Error>, Never> {
            await Self.execute(reason: reason, networkWatcher: watcher, logger: log, block: block)
        }
        sharedTask = task
        sharedScope = scope
        let result = await task.value
        if taskToken == token {
            sharedTask = nil
        }
        return result
    }

    private static func execute(
        reason: String,
        networkWatcher: NetworkWatcher,
        logger: FlashLogger,
        block: @escaping @Sendable (Int) async -> Result<Void, Error>
    ) async -> Result<Void, Error> {
        var result: Result<Void, Error> = .success(())
        var totalAttempts = 0
        var epochChanged = false
        repeat {
            let epoch = networkWatcher.currentEpoch()
            OperationTrace.event(
                logger: logger,
                action: "refresh-request",
                category: "network",
                outcome: nil,
                message: "refresh started reason=\(reason) epoch=\(epoch)"
            )
            let outcome = await executeAttempts(
                reason: reason,
                networkWatcher: networkWatcher,
                logger: logger,
                block: block,
                epoch: epoch
            )
            result = outcome.result
            totalAttempts += outcome.attempts
            epochChanged = networkWatcher.currentEpoch() != epoch
        } while epochChanged && totalAttempts < maxTotalAttempts
        return result
    }

    private static func executeAttempts(
        reason: String,
        networkWatcher: NetworkWatcher,
        logger: FlashLogger,
        block: @escaping @Sendable (Int) async -> Result<Void, Error>,
        epoch: Int
    ) async -> AttemptSummary {
        var result: Result<Void, Error> = .failure(RefreshFailure.notStarted)
        var attempt = 0
        var finished = false
        while attempt < maxAttempts && !finished {
            attempt += 1
            OperationTrace.event(
                logger: logger,
                action: "refresh-attempt",
                category: "network",
                outcome: nil,
                message: "refresh attempt reason=\(reason) epoch=\(epoch) attempt=\(attempt)"
            )
            let outcome = await runAttempt(
                block: block,
                networkWatcher: networkWatcher,
                logger: logger,
                epoch: epoch,
                attempt: attempt
            )
            result = outcome.result
            if outcome.stale {
                OperationTrace.event(
                    logger: logger,
                    action: "refresh-stale",
                    category: "network",
                    outcome: nil,
                    message: "refresh attempt abandoned after network epoch change epoch=\(epoch) attempt=\(attempt)"
                )
                finished = true
            } else {
                finished = isSuccess(result) || !isTransient(result) || attempt == maxAttempts
            }
            if !finished {
                let delayMs = retryDelaysMs[attempt - 1]
                OperationTrace.event(
                    logger: logger,
                    action: "refresh-retry",
                    category: "network",
                    outcome: nil,
                    message: "refresh retry scheduled reason=\(reason) attempt=\(attempt + 1) delayMs=\(delayMs)"
                )
                try? await Task.sleep(nanoseconds: UInt64(delayMs) * 1_000_000)
            }
        }
        return AttemptSummary(result: result, attempts: attempt)
    }

    private static func runAttempt(
        block: @escaping @Sendable (Int) async -> Result<Void, Error>,
        networkWatcher: NetworkWatcher,
        logger: FlashLogger,
        epoch: Int,
        attempt: Int
    ) async -> AttemptOutcome {
        await withTaskGroup(of: AttemptEvent.self) { group in
            group.addTask {
                let result = await block(attempt)
                return .completed(result)
            }
            group.addTask {
                await networkWatcher.waitForEpochChange(from: epoch)
                return .epochChanged
            }
            guard let first = await group.next() else {
                return AttemptOutcome(result: .failure(RefreshFailure.notStarted), stale: false)
            }
            group.cancelAll()
            switch first {
            case .completed(let result):
                return AttemptOutcome(result: result, stale: false)
            case .epochChanged:
                return AttemptOutcome(result: .failure(RefreshFailure.stale), stale: true)
            }
        }
    }

    private static func isSuccess(_ result: Result<Void, Error>) -> Bool {
        if case .success = result { return true }
        return false
    }

    private static func isTransient(_ result: Result<Void, Error>) -> Bool {
        guard case .failure(let error) = result else { return false }
        if error is CancellationError { return false }
        if let urlError = error as? URLError {
            return urlError.code != .cancelled
        }
        if let penguinLifeError = error as? PenguinLifeError, penguinLifeError.isNetworkFailure {
            return true
        }
        return false
    }

    private enum RefreshFailure: Error {
        case notStarted
        case stale
    }

    private enum AttemptEvent: Sendable {
        case completed(Result<Void, Error>)
        case epochChanged
    }

    private struct AttemptOutcome {
        let result: Result<Void, Error>
        let stale: Bool
    }

    private struct AttemptSummary {
        let result: Result<Void, Error>
        let attempts: Int
    }

    private static let maxAttempts = 3
    private static let maxTotalAttempts = 6
    private static let retryDelaysMs: [Int] = [1_000, 3_000]
}