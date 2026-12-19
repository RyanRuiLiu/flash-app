import Foundation

/// 日志上下文快照：由 `FlashLogger` 读取后写入 JSON 行。
struct LogContextSnapshot: Sendable {
    let traceId: String
    let category: String
    let action: String?
    let outcome: String?
    let errorMessage: String?
}

/// 单个操作的日志上下文；引用类型以便在结构化并发子任务间共享同一 trace。
final class TraceRecorder {
    let traceId: String
    private let lock = NSLock()
    private var category: String
    private var action: String?
    private var outcome: String?
    private var errorMessage: String?

    init(traceId: String, category: String, action: String?) {
        self.traceId = traceId
        self.category = category
        self.action = action
    }

    func snapshot() -> LogContextSnapshot {
        lock.lock()
        defer { lock.unlock() }
        return LogContextSnapshot(
            traceId: traceId,
            category: category,
            action: action,
            outcome: outcome,
            errorMessage: errorMessage,
        )
    }

    func currentOutcome() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return outcome
    }

    func setOutcome(_ value: String) {
        lock.lock()
        outcome = value
        lock.unlock()
    }

    func setError(_ message: String) {
        lock.lock()
        errorMessage = message
        lock.unlock()
    }

    /// 临时替换 `event.action` 与 `event.outcome` 记录子事件，结束后恢复。
    func withTemporary(action: String?, outcome: String?, _ body: () -> Void) {
        lock.lock()
        let previousAction = self.action
        let previousOutcome = self.outcome
        if let action { self.action = action }
        self.outcome = outcome
        lock.unlock()
        body()
        lock.lock()
        self.action = previousAction
        self.outcome = previousOutcome
        lock.unlock()
    }

    /// 脱离操作上下文记录独立事件：生成新 trace，记录后恢复原上下文。
    func withStandalone(action: String, category: String, outcome: String?, _ body: () -> Void) {
        lock.lock()
        let previousAction = self.action
        let previousCategory = self.category
        let previousOutcome = self.outcome
        let previousError = self.errorMessage
        self.action = action
        self.category = category
        self.outcome = outcome
        self.errorMessage = nil
        lock.unlock()
        body()
        lock.lock()
        self.action = previousAction
        self.category = previousCategory
        self.outcome = previousOutcome
        self.errorMessage = previousError
        lock.unlock()
    }
}

/// 业务操作边界：一个操作一个 W3C traceId（32 位十六进制），字段遵循 ECS。
///
/// 通过 Swift 并发任务本地值在异步调用链内传递上下文；非操作路径上的事件自带独立 traceId。
enum OperationTrace {
    @TaskLocal static var recorder: TraceRecorder?

    /// 执行一个操作块并记录起止；块内需以 `success` / `failure` / `outcome` 显式记录结果，
    /// 未记录时按 `unknown` 收口。
    static func run<T>(
        logger: FlashLogger,
        action: String,
        category: String = "process",
        freshTrace: Bool = false,
        _ block: () async throws -> T
    ) async throws -> T {
        let existing = recorder
        let target: TraceRecorder
        if freshTrace || existing == nil {
            target = TraceRecorder(traceId: newTraceId(), category: category, action: action)
        } else {
            target = existing!
        }
        return try await $recorder.withValue(target) {
            if existing != nil, !freshTrace {
                withTemporaryAction(action) {
                    logger.info("operation start")
                }
            } else {
                logger.info("operation start")
            }
            do {
                let result = try await block()
                if target.currentOutcome() == nil {
                    withTemporaryAction(action) {
                        target.setOutcome("unknown")
                        logger.info("operation outcome not recorded")
                    }
                }
                return result
            } catch is CancellationError {
                if target.currentOutcome() == nil {
                    withTemporaryAction(action) {
                        target.setOutcome("unknown")
                        logger.info("operation cancelled")
                    }
                }
                throw CancellationError()
            } catch {
                if target.currentOutcome() == nil {
                    target.setError(describe(error))
                    withTemporaryAction(action) {
                        target.setOutcome("failure")
                        logger.warn("operation failed", error: error)
                    }
                }
                throw error
            }
        }
    }

    /// 操作内成功结果。
    static func success(_ logger: FlashLogger, _ message: String) {
        recorder?.setOutcome("success")
        logger.info(message)
    }

    /// 操作内自定义结果。
    static func outcome(_ logger: FlashLogger, _ outcome: String, _ message: String) {
        recorder?.setOutcome(outcome)
        logger.info(message)
    }

    /// 操作内失败结果；异常描述写入 `error.message`，堆栈随日志输出。
    static func failure(_ logger: FlashLogger, _ error: Error? = nil, _ message: String) {
        let target = recorder
        if let error {
            target?.setError(describe(error))
            target?.setOutcome("failure")
            logger.warn(message, error: error)
        } else {
            target?.setOutcome("failure")
            logger.warn(message)
        }
    }

    /// 操作内子事件：沿用当前 traceId，只切换 `event.action` 与可选结果。
    static func subEvent(_ logger: FlashLogger, _ action: String, _ outcome: String?, _ message: String) {
        if let target = recorder {
            target.withTemporary(action: action, outcome: outcome) {
                logger.info(message)
            }
        } else {
            event(logger: logger, action: action, category: "process", outcome: outcome, message: message)
        }
    }

    /// 独立事件（不属于某个操作），自带新 traceId。
    static func event(
        logger: FlashLogger,
        action: String,
        category: String,
        outcome: String? = nil,
        message: String
    ) {
        let standalone = TraceRecorder(traceId: newTraceId(), category: category, action: action)
        standalone.setOutcomeIfPresent(outcome)
        let previous = recorder
        $recorder.withValue(standalone) {
            if outcome == "failure" {
                logger.warn(message)
            } else {
                logger.info(message)
            }
        }
        _ = previous
    }

    /// 操作上下文中记录失败子事件时使用；无上下文时按独立事件记录。
    static func failureOrEvent(
        logger: FlashLogger,
        error: Error?,
        action: String,
        category: String,
        message: String
    ) {
        if recorder != nil {
            failure(logger, error, message)
        } else {
            event(logger: logger, action: action, category: category, outcome: "failure", message: message)
        }
    }

    static func describe(_ error: Error) -> String {
        if let localized = error as? LocalizedError, let description = localized.errorDescription {
            return description
        }
        return String(describing: error)
    }

    private static func withTemporaryAction(_ action: String, _ body: () -> Void) {
        guard let target = recorder else {
            body()
            return
        }
        let snapshot = target.snapshot()
        target.withTemporary(action: action, outcome: snapshot.outcome, body)
    }

    private static func newTraceId() -> String {
        UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased()
    }
}

private extension TraceRecorder {
    func setOutcomeIfPresent(_ outcome: String?) {
        if let outcome { setOutcome(outcome) }
    }
}