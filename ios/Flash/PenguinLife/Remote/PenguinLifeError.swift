import Foundation

/// 胖乖生活错误分类：传输失败与业务失败统一收口。业务类错误的描述即服务端 `msg` 原文。
enum PenguinLifeError: Error, LocalizedError {
    /// token 无效或已失效（信封 `code = 2`）。
    case notLoggedIn(String)
    /// 短信验证码错误（信封 `code = 1001`）。
    case invalidSmsCode(String)
    /// 其余业务错误；`code = 200` 等非 0 成功码也归此类。
    case business(code: Int, message: String)
    /// HTTP 传输失败或响应不可解析。
    case network(String)

    var messageText: String {
        switch self {
        case .notLoggedIn(let message):
            return message
        case .invalidSmsCode(let message):
            return message
        case .business(_, let message):
            return message
        case .network(let message):
            return message
        }
    }

    var errorDescription: String? {
        messageText
    }

    var isNetworkFailure: Bool {
        if case .network = self { return true }
        return false
    }
}

/// 胖乖生活网关响应信封；仅 `code == 0` 表示业务成功。
struct PenguinLifeApiEnvelope: Decodable {
    let code: Int
    let msg: String?
    let data: JSONValue?
    let t: Int64?

    var isSuccess: Bool {
        code == 0
    }

    /// 业务失败时抛出对应 `PenguinLifeError`。
    func requireSuccess() throws {
        if !isSuccess {
            throw toPenguinLifeError()
        }
    }

    /// 解码 `data`；缺载荷或为 null 视为业务错误。
    func requireData<T: Decodable>(_ type: T.Type) throws -> T {
        try requireSuccess()
        guard let data, data != .null else {
            throw PenguinLifeError.business(code: code, message: msg ?? "")
        }
        do {
            return try PenguinLifeJson.decode(type, from: data)
        } catch {
            throw PenguinLifeError.network("响应数据解析失败")
        }
    }

    /// 从成功信封解析布尔 `data`（JSON true/false 或 "true"/"false" 字符串）。
    func decodeBooleanData() -> Bool? {
        data?.boolValue
    }

    /// 信封业务码到错误类型的映射（`msg` 原文随错误携带）。
    func toPenguinLifeError() -> PenguinLifeError {
        switch code {
        case 2:
            return .notLoggedIn(msg ?? "")
        case 1001:
            return .invalidSmsCode(msg ?? "")
        default:
            return .business(code: code, message: msg ?? "")
        }
    }
}

/// 把任意异常归入胖乖生活错误分类。
func toPenguinLifeError(_ error: Error) -> PenguinLifeError {
    if let penguinLifeError = error as? PenguinLifeError {
        return penguinLifeError
    }
    return .network(OperationTrace.describe(error))
}