import Foundation

/// 统一的网络类失败文案：传输失败（DNS/超时/无业务体 HTTP/解析）不再透出底层技术串。
let penguinLifeNetworkFailureMessage = "网络异常，请稍后重试"

/// 业务族错误（服务端已给出原因）的服务端 `msg` 原文；原文缺失（null 与空白）与传输/解析类返回 nil。
func penguinLifeBusinessMessageOrNull(_ error: Error) -> String? {
    let mapped = toPenguinLifeError(error)
    let message: String
    switch mapped {
    case .notLoggedIn(let value), .invalidSmsCode(let value), .business(_, let value):
        message = value
    case .network:
        return nil
    }
    return message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : message
}

/// 统一的用户可读文案：业务错误透传服务端 `msg` 原文；传输失败为统一网络文案。
func penguinLifeUserMessage(_ error: Error) -> String {
    penguinLifeBusinessMessageOrNull(error) ?? penguinLifeNetworkFailureMessage
}