import Foundation

/// 命令成功且服务端未提供终态文案时的用户提示。
let showerCommandOkMessage = "操作成功"

/// 浴室失败用户文案：业务失败透传服务端原文；传输失败统一网络文案。
func showerFailureMessage(_ error: Error) -> String {
    if let business = error as? ShowerBusinessError {
        let message = business.message.trimmingCharacters(in: .whitespacesAndNewlines)
        if !message.isEmpty {
            return message
        }
    }
    return ShowerApiConfig.networkFailureMessage
}

/// 业务失败：服务端终态文案或接口语义错误原文。
struct ShowerBusinessError: Error, LocalizedError, Equatable {
    let message: String

    init(_ message: String) {
        self.message = message
    }

    var errorDescription: String? {
        message
    }
}

/// 会话引导超时内部标记错误。
struct ShowerTimeoutError: Error {}

/// 浴室模块的 Ryan Liu 账号会话；JSON 字段缺失时按空串处理。
struct ShowerAuthSession: Codable, Equatable {
    var accessToken: String = ""
    var refreshToken: String = ""
    var subject: String = ""
    var username: String = ""
    var name: String = ""

    init(
        accessToken: String = "",
        refreshToken: String = "",
        subject: String = "",
        username: String = "",
        name: String = ""
    ) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.subject = subject
        self.username = username
        self.name = name
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        accessToken = try container.decodeIfPresent(String.self, forKey: .accessToken) ?? ""
        refreshToken = try container.decodeIfPresent(String.self, forKey: .refreshToken) ?? ""
        subject = try container.decodeIfPresent(String.self, forKey: .subject) ?? ""
        username = try container.decodeIfPresent(String.self, forKey: .username) ?? ""
        name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
    }

    var isLoggedIn: Bool {
        accessToken.trimmedNonBlank != nil && refreshToken.trimmedNonBlank != nil
    }

    /// 账号显示文案：昵称与用户名同时存在时为「昵称（用户名）」，仅缺失任一字段时展示可用值。
    var accountLabel: String {
        let hasName = name.trimmedNonBlank != nil
        let hasUsername = username.trimmedNonBlank != nil
        if hasName && hasUsername {
            return "\(name)（\(username)）"
        }
        if hasName {
            return name
        }
        return username
    }
}

/// 单行账密：学号 + 密码。
struct ShowerCredentialPair: Codable, Equatable {
    var studentId: String = ""
    var password: String = ""

    init(studentId: String = "", password: String = "") {
        self.studentId = studentId
        self.password = password
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        studentId = try container.decodeIfPresent(String.self, forKey: .studentId) ?? ""
        password = try container.decodeIfPresent(String.self, forKey: .password) ?? ""
    }
}

/// 账密组配置；列表顺序即分配优先级。
struct ShowerCredentials: Equatable {
    var pairs: [ShowerCredentialPair] = []

    static let passwordLength = 6

    init(pairs: [ShowerCredentialPair] = []) {
        self.pairs = pairs
    }

    /// 密码规则：6 位 ASCII 数字。
    static func isValidPassword(_ value: String) -> Bool {
        let scalars = Array(value.unicodeScalars)
        guard scalars.count == passwordLength else { return false }
        return scalars.allSatisfy { $0.value >= 48 && $0.value <= 57 }
    }

    /// 密码输入规范化：全角数字转为半角，仅保留 ASCII 数字并截取前 6 位，与密码校验规则一致。
    static func normalizePasswordInput(_ value: String) -> String {
        let halfwidth = value.applyingTransform(.fullwidthToHalfwidth, reverse: false) ?? value
        var result = ""
        var count = 0
        for scalar in halfwidth.unicodeScalars where scalar.value >= 48 && scalar.value <= 57 {
            result.unicodeScalars.append(scalar)
            count += 1
            if count == passwordLength {
                break
            }
        }
        return result
    }
}

/// 浴室喷头状态。
struct ShowerDoor: Equatable {
    var doorNo: Int
    var state: String
    var certno: String
    var openTime: Int64
    var inTime: Int64
    var closeTime: Int64

    init(
        doorNo: Int,
        state: String = "",
        certno: String = "",
        openTime: Int64 = 0,
        inTime: Int64 = 0,
        closeTime: Int64 = 0
    ) {
        self.doorNo = doorNo
        self.state = state
        self.certno = certno
        self.openTime = openTime
        self.inTime = inTime
        self.closeTime = closeTime
    }
}

/// 今晚延长服务状态。
enum ShowerHoldState: String, Equatable {
    case none
    case pending
    case arming
    case applied
}

/// 恢复常规电源计划的响应结果。
enum ShowerResumeOutcome: Equatable {
    case resumed
    case cancelled
    case notHolding
}

/// 水控命令方向。
enum ShowerWaterAction: Equatable {
    case open
    case close
}

/// 水控板状态编码：低 3 位有效，bit0 为授权出水位。
private let showerWaterAuthorizedBit = 0x01
private let showerWaterStatusWaitReset = 0x03
private let showerWaterStatusButtonOnly = 0x02
private let showerWaterStatusLowMask = 0x07

/// 水控板状态是否在已知编码范围内。
func isKnownWaterStatus(_ status: Int?) -> Bool {
    guard let status else { return false }
    return (status & ~showerWaterStatusLowMask) == 0
}

/// 水控板状态是否表示已授权出水。
func isWaterAuthorized(_ status: Int?) -> Bool {
    guard let status, isKnownWaterStatus(status) else { return false }
    return (status & showerWaterAuthorizedBit) != 0
}

/// 水控命令完成后的状态提示文案。
func waterActionResultText(action: ShowerWaterAction, status: Int?) -> String {
    let low: Int?
    if let status, isKnownWaterStatus(status) {
        low = status & showerWaterStatusLowMask
    } else {
        low = nil
    }
    switch action {
    case .open:
        if low == showerWaterStatusWaitReset {
            return "已授权出水，请先关闭电磁阀再重新打开出水"
        }
        return "已授权出水，打开电磁阀即可出水"
    case .close:
        if low == showerWaterStatusButtonOnly {
            return "已断水，电磁阀仍打开，再按一次即可关闭"
        }
        return "已断水"
    }
}

/// 浴室本地偏好键。
enum ShowerPreferenceKeys {
    static let pairs = "pairs"
    static let authSession = "auth_session"
}