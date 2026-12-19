import Foundation

/// 前后台切换驱动 WSS 会话；默认网络变更经全局 NetworkWatcher 转发。
@MainActor
final class ShowerAppForegroundWatcher {
    private let repository: ShowerRepository
    private let networkWatcher: NetworkWatcher
    private var networkHandlerId: UUID?

    init(repository: ShowerRepository, networkWatcher: NetworkWatcher) {
        self.repository = repository
        self.networkWatcher = networkWatcher
    }

    /// 进程启动即注册默认网络变更转发，并按前台状态驱动会话。
    func start() {
        if networkHandlerId == nil {
            let repository = self.repository
            networkHandlerId = networkWatcher.addDefaultNetworkChangedHandler {
                repository.onDefaultNetworkChanged()
            }
        }
        repository.setAppForeground(true)
    }

    /// 应用前后台切换。
    func setForeground(_ foreground: Bool) {
        repository.setAppForeground(foreground)
    }
}