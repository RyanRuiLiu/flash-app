import Foundation

/// 星火助手本地配置与会话的合并状态（设置界面的共享事实）。
struct XinghuoSettingsState: Equatable {
    var enabled: Bool = false
    var session: XinghuoSession = XinghuoSession()
}