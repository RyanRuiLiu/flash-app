import Foundation

/// 星火助手专属本地偏好键。
enum XinghuoPreferenceKeys {
    /// 启用开关（明文布尔）：是否走星火助手。
    static let enabled = "xinghuo_enabled"

    /// 登录账号（密文）。
    static let account = "xinghuo_account"

    /// 登录密码（密文）：用于会话失效后的自动重登。
    static let password = "xinghuo_password"

    /// 会话 token（密文）：Bearer 凭据。
    static let token = "xinghuo_token"
}