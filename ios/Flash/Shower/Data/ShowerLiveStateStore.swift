import Combine
import Foundation

/// 浴室首页实时状态快照：所有展示字段在同一快照内一致更新。
struct ShowerLiveState: Equatable {
    var isSocketConnected = false
    var deviceOnline = false
    var doors: [ShowerDoor] = []
    var clockSkewSeconds = 0.0
    var hasCompletedLiveRefresh = false
    var isLiveRefreshInFlight = false
    var liveRefreshFailed = false
}

/// 浴室首页实时状态仓库：推送与快照核对并发改写时以锁保护。
final class ShowerLiveStateStore {
    let liveState = CurrentValueSubject<ShowerLiveState, Never>(ShowerLiveState())

    // 递归锁：订阅回调内再次发布状态时避免同线程重入死锁。
    private let lock = NSRecursiveLock()

    /// WSS 传输快照原子覆盖连接、在线、喷头、钟偏与首屏完成标志，保留引导进行中与失败标志。
    func publishLiveState(
        isSocketConnected: Bool,
        deviceOnline: Bool,
        doors: [ShowerDoor],
        clockSkewSeconds: Double,
        hasCompletedLiveRefresh: Bool
    ) {
        update { current in
            var next = current
            next.isSocketConnected = isSocketConnected
            next.deviceOnline = deviceOnline
            next.doors = doors
            next.clockSkewSeconds = clockSkewSeconds
            next.hasCompletedLiveRefresh = hasCompletedLiveRefresh
            return next
        }
    }

    /// 引导开始：同一快照内标记进行中并清除上一次失败。
    func beginLiveRefresh() {
        update { current in
            var next = current
            next.isLiveRefreshInFlight = true
            next.liveRefreshFailed = false
            return next
        }
    }

    /// 引导结束：清除进行中标志。
    func endLiveRefresh() {
        update { current in
            var next = current
            next.isLiveRefreshInFlight = false
            return next
        }
    }

    /// 原子变换快照；值未变化时不下发，避免重复推送触发下游整卡状态重算。
    func update(_ transform: (ShowerLiveState) -> ShowerLiveState) {
        lock.lock()
        let current = liveState.value
        let next = transform(current)
        if next != current {
            liveState.send(next)
        }
        lock.unlock()
    }
}