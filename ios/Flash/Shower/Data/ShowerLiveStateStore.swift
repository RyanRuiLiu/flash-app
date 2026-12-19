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
        self.isSocketConnected.send(isSocketConnected)
        self.deviceOnline.send(deviceOnline)
        self.doors.send(doors)
        self.clockSkewSeconds.send(clockSkewSeconds)
        self.hasCompletedLiveRefresh.send(hasCompletedLiveRefresh)
        lock.unlock()
    }

    func applyLiveRefreshOutcome(_ result: Result<Void, Error>) {
        lock.lock()
        switch result {
        case .success:
            liveRefreshFailed.send(false)
        case .failure:
            liveRefreshFailed.send(true)
        }
        lock.unlock()
    }
}