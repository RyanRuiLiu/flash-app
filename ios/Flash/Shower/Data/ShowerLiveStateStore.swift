import Combine
import Foundation

/// 浴室首页实时状态仓库：推送与快照核对并发改写时以锁保护。
final class ShowerLiveStateStore {
    let isSocketConnected = CurrentValueSubject<Bool, Never>(false)
    let deviceOnline = CurrentValueSubject<Bool, Never>(false)
    let doors = CurrentValueSubject<[ShowerDoor], Never>([])
    let clockSkewSeconds = CurrentValueSubject<Double, Never>(0.0)
    let hasCompletedLiveRefresh = CurrentValueSubject<Bool, Never>(false)
    let liveRefreshFailed = CurrentValueSubject<Bool, Never>(false)

    // 递归锁：订阅回调内再次发布状态时避免同线程重入死锁。
    private let lock = NSRecursiveLock()

    func publishLiveState(
        isSocketConnected: Bool,
        deviceOnline: Bool,
        doors: [ShowerDoor],
        clockSkewSeconds: Double,
        hasCompletedLiveRefresh: Bool
    ) {
        lock.lock()
        publishIfChanged(self.isSocketConnected, isSocketConnected)
        publishIfChanged(self.deviceOnline, deviceOnline)
        publishIfChanged(self.doors, doors)
        publishIfChanged(self.clockSkewSeconds, clockSkewSeconds)
        publishIfChanged(self.hasCompletedLiveRefresh, hasCompletedLiveRefresh)
        lock.unlock()
    }

    func applyLiveRefreshOutcome(_ result: Result<Void, Error>) {
        lock.lock()
        switch result {
        case .success:
            publishIfChanged(liveRefreshFailed, false)
        case .failure:
            publishIfChanged(liveRefreshFailed, true)
        }
        lock.unlock()
    }

    /// 仅值变化时下发，避免重复推送触发下游整卡状态重算。
    private func publishIfChanged<Value: Equatable>(
        _ subject: CurrentValueSubject<Value, Never>,
        _ value: Value
    ) {
        if subject.value != value {
            subject.send(value)
        }
    }
}