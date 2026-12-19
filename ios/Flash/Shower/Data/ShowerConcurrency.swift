import Foundation

/// 异步互斥锁：按申请顺序串行执行异步临界区；等待期间取消时抛出 CancellationError。
final class ShowerAsyncMutex {
    private let lock = NSLock()
    private var isLocked = false
    private var waiters: [(id: UUID, continuation: CheckedContinuation<Void, Error>)] = []

    func withLock<T>(_ operation: () async throws -> T) async throws -> T {
        try await acquire()
        if Task.isCancelled {
            release()
            throw CancellationError()
        }
        defer { release() }
        return try await operation()
    }

    private func acquire() async throws {
        if Task.isCancelled { throw CancellationError() }
        let waiterId = UUID()
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                lock.lock()
                if Task.isCancelled {
                    lock.unlock()
                    continuation.resume(throwing: CancellationError())
                    return
                }
                if !isLocked {
                    isLocked = true
                    lock.unlock()
                    continuation.resume()
                } else {
                    waiters.append((id: waiterId, continuation: continuation))
                    lock.unlock()
                }
            }
        } onCancel: {
            self.cancelWaiter(id: waiterId)
        }
    }

    private func cancelWaiter(id: UUID) {
        let cancelled: CheckedContinuation<Void, Error>?
        lock.lock()
        if let index = waiters.firstIndex(where: { $0.id == id }) {
            cancelled = waiters.remove(at: index).continuation
        } else {
            cancelled = nil
        }
        lock.unlock()
        cancelled?.resume(throwing: CancellationError())
    }

    private func release() {
        let next: CheckedContinuation<Void, Error>?
        lock.lock()
        if waiters.isEmpty {
            isLocked = false
            next = nil
        } else {
            next = waiters.removeFirst().continuation
        }
        lock.unlock()
        next?.resume()
    }
}

/// 一次性引导结果等待器：首个完成结果生效，后续完成忽略。
final class ShowerBootstrapWaiter {
    private let lock = NSLock()
    private var result: Result<Void, Error>?
    private var waiters: [CheckedContinuation<Result<Void, Error>, Never>] = []

    func complete(_ result: Result<Void, Error>) {
        lock.lock()
        guard self.result == nil else {
            lock.unlock()
            return
        }
        self.result = result
        let pending = waiters
        waiters.removeAll()
        lock.unlock()
        pending.forEach { $0.resume(returning: result) }
    }

    func wait() async -> Result<Void, Error> {
        await withCheckedContinuation { (continuation: CheckedContinuation<Result<Void, Error>, Never>) in
            lock.lock()
            if let result {
                lock.unlock()
                continuation.resume(returning: result)
            } else {
                waiters.append(continuation)
                lock.unlock()
            }
        }
    }
}