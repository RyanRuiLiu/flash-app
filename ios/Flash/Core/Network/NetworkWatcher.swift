import Combine
import Foundation
import Network

/// 全局网络状态源：以系统路径监视器回报的默认网络实况为准。
///
/// - `networkEpoch`：默认网络路径或可用性变化时递增，刷新据此判定在途结果是否过期；
/// - `addRestoredHandler`：不可用 → 可用跃迁时通知订阅方，并补发最近一次恢复事件；
/// - `addDefaultNetworkChangedHandler`：默认网络切换或恢复可用时通知订阅方（不含首次路径回报）。
final class NetworkWatcher: ObservableObject {
    static let shared = NetworkWatcher()

    private let logger = FlashLogger(name: "NetworkWatcher")
    private let monitor = NWPathMonitor()
    private let monitorQueue = DispatchQueue(label: "com.ryanliu.flash.network-monitor")
    private let lock = NSLock()
    private var epoch = 0
    private var validated = false
    private var defaultInterface: String?
    private var hasReceivedInitialPath = false
    private var restoredHandlers: [UUID: () -> Void] = [:]
    private var defaultNetworkChangedHandlers: [UUID: () -> Void] = [:]
    private var pendingRestored = false

    /// 默认网络代次。
    @Published private(set) var networkEpoch = 0

    init() {
        monitor.pathUpdateHandler = { [weak self] path in
            self?.apply(path: path)
        }
        monitor.start(queue: monitorQueue)
    }

    /// 订阅网络恢复事件（不可用 → 可用）；订阅时补发最近一次尚未消费的恢复。
    func addRestoredHandler(_ handler: @escaping () -> Void) -> UUID {
        let id = UUID()
        var replay = false
        lock.lock()
        restoredHandlers[id] = handler
        if pendingRestored {
            pendingRestored = false
            replay = true
        }
        lock.unlock()
        if replay {
            DispatchQueue.main.async {
                handler()
            }
        }
        return id
    }

    func removeRestoredHandler(_ id: UUID) {
        lock.lock()
        restoredHandlers.removeValue(forKey: id)
        lock.unlock()
    }

    /// 订阅默认网络变更事件（切换到新的默认网络或网络恢复可用）；订阅不回放历史事件。
    func addDefaultNetworkChangedHandler(_ handler: @escaping () -> Void) -> UUID {
        let id = UUID()
        lock.lock()
        defaultNetworkChangedHandlers[id] = handler
        lock.unlock()
        return id
    }

    func removeDefaultNetworkChangedHandler(_ id: UUID) {
        lock.lock()
        defaultNetworkChangedHandlers.removeValue(forKey: id)
        lock.unlock()
    }

    func currentEpoch() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return epoch
    }

    /// 等待网络代次离开指定值；以 50 ms 轮询实现，调用方取消时立即返回。
    func waitForEpochChange(from epoch: Int) async {
        while !Task.isCancelled && currentEpoch() == epoch {
            try? await Task.sleep(nanoseconds: 50_000_000)
        }
    }

    private func apply(path: NWPath) {
        let satisfied = path.status == .satisfied
        let interface = path.availableInterfaces.first?.name
        var handlers: [() -> Void] = []
        var changedHandlers: [() -> Void] = []
        var events: [(String, String)] = []
        var newEpoch = 0

        lock.lock()
        if !hasReceivedInitialPath {
            hasReceivedInitialPath = true
            validated = satisfied
            defaultInterface = interface
            lock.unlock()
            return
        }
        let previousValidated = validated
        let previousInterface = defaultInterface
        defaultInterface = interface
        validated = satisfied
        if previousInterface != interface || previousValidated != satisfied {
            epoch += 1
        }
        newEpoch = epoch
        if previousValidated && !satisfied {
            events.append(("network-lost", "default network unavailable"))
        }
        if !previousValidated && satisfied {
            if restoredHandlers.isEmpty {
                pendingRestored = true
            }
            handlers = Array(restoredHandlers.values)
            events.append(("network-restored", "default network validated"))
        }
        if let previousInterface, let interface, previousInterface != interface {
            events.append(("network-default-changed", "default network changed"))
        }
        if satisfied && (previousInterface != interface || !previousValidated) {
            changedHandlers = Array(defaultNetworkChangedHandlers.values)
        }
        lock.unlock()

        DispatchQueue.main.async { [weak self] in
            self?.networkEpoch = newEpoch
        }
        for (action, message) in events {
            OperationTrace.event(
                logger: logger,
                action: action,
                category: "network",
                outcome: nil,
                message: message
            )
        }
        if !handlers.isEmpty {
            DispatchQueue.main.async {
                handlers.forEach { $0() }
            }
        }
        if !changedHandlers.isEmpty {
            DispatchQueue.main.async {
                changedHandlers.forEach { $0() }
            }
        }
    }
}