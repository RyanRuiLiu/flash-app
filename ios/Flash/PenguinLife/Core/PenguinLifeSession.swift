import Foundation

/// 胖乖生活登录会话。空串 `token` 表示未登录。
struct PenguinLifeSession: Equatable {
    var token: String = ""
    var phone: String = ""

    var isLoggedIn: Bool {
        !token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

/// 会话内存 SSOT：鉴权层与仓储按请求同步读取。
final class PenguinLifeSessionHolder: PenguinLifeSessionProviding {
    private let lock = NSLock()
    private let logger = FlashLogger(name: "PenguinLifeSessionHolder")
    private var current = PenguinLifeSession()
    private var hydrated = false
    private var observers: [UUID: (PenguinLifeSession) -> Void] = [:]

    var session: PenguinLifeSession {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    func set(_ session: PenguinLifeSession) {
        lock.lock()
        current = session
        let handlers = Array(observers.values)
        lock.unlock()
        handlers.forEach { $0(session) }
    }

    /// 订阅会话变更；回调在调用线程触发，界面侧需自行切回主线程。
    @discardableResult
    func addObserver(_ handler: @escaping (PenguinLifeSession) -> Void) -> UUID {
        let id = UUID()
        lock.lock()
        observers[id] = handler
        lock.unlock()
        return id
    }

    func removeObserver(_ id: UUID) {
        lock.lock()
        observers.removeValue(forKey: id)
        lock.unlock()
    }

    /// 磁盘首读水合完成时置位；进程级一次，重复调用无副作用。
    func markHydrated() {
        lock.lock()
        hydrated = true
        lock.unlock()
    }

    /// 返回当前会话 token；等待磁盘水合最多 3 秒，超时按当前内存会话继续并记录事件。
    func authorizationToken() async -> String {
        let completed = await awaitHydration(timeoutMs: Self.hydrationWaitMs)
        if !completed {
            OperationTrace.event(
                logger: logger,
                action: "http-auth",
                category: "network",
                outcome: "failure",
                message: "session hydration timeout, request sent with in-memory session"
            )
        }
        return session.token
    }

    private func awaitHydration(timeoutMs: Int) async -> Bool {
        let deadline = Date().addingTimeInterval(Double(timeoutMs) / 1000)
        while !isHydrated() && Date() < deadline && !Task.isCancelled {
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        return isHydrated()
    }

    private func isHydrated() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return hydrated
    }

    private static let hydrationWaitMs = 3_000
}