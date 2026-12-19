import Foundation

/// 星火助手错误分类：业务失败携带可直接展示的用户文案，传输与解析失败统一归为网络错误。
enum XinghuoError: Error, LocalizedError, Equatable {
    /// 业务失败（信封非 0、缺载荷、会话 token 为空等）；`message` 为服务端原文或统一文案。
    case business(String)
    /// HTTP 传输失败、非 2xx 响应或响应不可解析。
    case network(String)

    var messageText: String {
        switch self {
        case .business(let message):
            return message
        case .network(let message):
            return message
        }
    }

    var errorDescription: String? {
        messageText
    }
}