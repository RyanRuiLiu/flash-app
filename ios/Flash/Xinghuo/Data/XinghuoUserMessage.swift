import Foundation

/// 统一的星火助手传输失败文案。
let xinghuoNetworkFailureMessage = "网络异常，请稍后重试"

/// 星火助手失败的用户文案：业务失败用服务端原文，其余失败统一网络文案。
func xinghuoUserMessage(_ error: Error) -> String {
    if let xinghuoError = error as? XinghuoError, case .business(let message) = xinghuoError {
        return message
    }
    return xinghuoNetworkFailureMessage
}