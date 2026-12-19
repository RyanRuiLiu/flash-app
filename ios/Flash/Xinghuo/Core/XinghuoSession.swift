import Foundation

/// 星火助手会话：Bearer token 与登录账号。
struct XinghuoSession: Equatable {
    var token: String = ""
    var account: String = ""

    /// 是否已登录。
    var isLoggedIn: Bool {
        !token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

/// 进程内当前会话快照，供鉴权头注入同步读取。
final class XinghuoSessionHolder {
    private let lock = NSLock()
    private var current = XinghuoSession()
    private var hydrated = false

    /// 当前会话；无写入时为空会话。
    var session: XinghuoSession {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    func set(_ session: XinghuoSession) {
        lock.lock()
        current = session
        lock.unlock()
    }

    /// 等待磁盘首读水合完成；返回 false 表示超时未水合（磁盘读取异常），调用方按当前内存会话继续。
    func awaitHydration(timeoutMs: Int) async -> Bool {
        let deadline = Date().addingTimeInterval(Double(timeoutMs) / 1000)
        while !isHydrated() && Date() < deadline && !Task.isCancelled {
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        return isHydrated()
    }

    /// 磁盘首读水合完成时置位；进程级一次，重复调用无副作用。
    func markHydrated() {
        lock.lock()
        hydrated = true
        lock.unlock()
    }

    private func isHydrated() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return hydrated
    }
}