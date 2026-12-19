import Foundation

/// 星火助手本地数据源：开关与登录信息的本地偏好 SSOT。
///
/// 启用开关为明文布尔；账号、密码、token 各自加密落盘。三键均未写入时按未登录
/// 发布（不写盘）；密文损坏时清空登录信息。Holder 仍持有会话明文。
final class XinghuoLocalDataSource {
    /// 星火助手凭据加密的密钥链密钥别名（与 Android Keystore keyAlias 一致）。
    static let secretKeyAlias = "xinghuo_credentials"

    private let logger = FlashLogger(name: "XinghuoLocalDataSource")
    private let preferences: FlashPreferences
    private let sessionHolder: XinghuoSessionHolder
    private let secretCipher: FlashSecretCipher
    private let lock = NSLock()
    private var state = XinghuoSettingsState()
    private var hydrationLogged = false

    init(
        preferences: FlashPreferences,
        sessionHolder: XinghuoSessionHolder,
        secretCipher: FlashSecretCipher
    ) {
        self.preferences = preferences
        self.sessionHolder = sessionHolder
        self.secretCipher = secretCipher
    }

    /// 当前本地配置与会话；`hydrate` / `saveLogin` 后立刻持有当前值。
    var settings: XinghuoSettingsState {
        lock.lock()
        defer { lock.unlock() }
        return state
    }

    /// 读取本地偏好并发布进程内会话；密文损坏时清空登录信息；完成后置位 Holder 水合门控。
    func hydrate() {
        let enabled = preferences.bool(forKey: XinghuoPreferenceKeys.enabled)
        switch decodeAuth(enabled: enabled) {
        case .corrupt:
            OperationTrace.subEvent(
                logger,
                "storage-corrupt",
                "failure",
                "xinghuo credentials corrupt, clearing local credentials"
            )
            try? clearAuth()
            // 清空凭据时内存开关态尚未装载，按磁盘开关恢复，与 Android 清空后重新水合的结果一致。
            publish(enabled: enabled, session: XinghuoSession())
        case .storageUnavailable:
            OperationTrace.subEvent(
                logger,
                "storage-read",
                "failure",
                "xinghuo credentials keychain unavailable, keeping local credentials"
            )
            publish(enabled: enabled, session: XinghuoSession())
        case .ok(let storedEnabled, let session):
            publish(enabled: storedEnabled, session: session)
        }
        sessionHolder.markHydrated()
        if !hydrationLogged {
            hydrationLogged = true
            OperationTrace.event(
                logger: logger,
                action: "storage-read",
                category: "database",
                outcome: "success",
                message: "xinghuo login info hydrated loggedIn=\(sessionHolder.session.isLoggedIn)"
            )
        }
    }

    /// 保存启用开关（明文）。
    func saveEnabled(_ enabled: Bool) {
        preferences.set(enabled, forKey: XinghuoPreferenceKeys.enabled)
        lock.lock()
        state.enabled = enabled
        lock.unlock()
        OperationTrace.subEvent(
            logger,
            "storage-write",
            "success",
            "xinghuo enabled preference stored value=\(enabled)"
        )
    }

    /// 保存登录信息：账号、密码、token 各自加密落盘，并发布进程内会话。
    func saveLogin(session: XinghuoSession, password: String) throws {
        let encryptedAccount = try encryptField(session.account)
        let encryptedPassword = try encryptField(password)
        let encryptedToken = try encryptField(session.token)
        preferences.set(encryptedAccount, forKey: XinghuoPreferenceKeys.account)
        preferences.set(encryptedPassword, forKey: XinghuoPreferenceKeys.password)
        preferences.set(encryptedToken, forKey: XinghuoPreferenceKeys.token)
        publish(enabled: settings.enabled, session: session)
        let action =
            session.token.trimmedNonBlank == nil && session.account.trimmedNonBlank == nil
            ? "storage-delete"
            : "storage-write"
        OperationTrace.subEvent(logger, action, "success", "xinghuo login info stored")
    }

    /// 清除本地登录信息（开关不动）。
    func clearAuth() throws {
        try saveLogin(session: XinghuoSession(), password: "")
    }

    /// 已存登录凭据（解密后）；未配置/损坏/读取失败返回 nil，供会话失效自动重登。
    func storedCredentials() -> (account: String, password: String)? {
        guard case .value(let account) = decodeField(preferences.string(forKey: XinghuoPreferenceKeys.account)),
              case .value(let password) = decodeField(preferences.string(forKey: XinghuoPreferenceKeys.password)),
              account.trimmedNonBlank != nil, password.trimmedNonBlank != nil else {
            return nil
        }
        return (account, password)
    }

    private func publish(enabled: Bool, session: XinghuoSession) {
        sessionHolder.set(session)
        lock.lock()
        state = XinghuoSettingsState(enabled: enabled, session: session)
        lock.unlock()
    }

    private func encryptField(_ plaintext: String) throws -> String {
        if plaintext.isEmpty {
            return ""
        }
        return try secretCipher.encrypt(plaintext)
    }

    /// 解码登录信息：三键均缺失为未登录（不写盘）；密文损坏为 corrupt；密钥链读取失败为 storageUnavailable。
    private func decodeAuth(enabled: Bool) -> AuthDecode {
        let accountRaw = preferences.string(forKey: XinghuoPreferenceKeys.account)
        let passwordRaw = preferences.string(forKey: XinghuoPreferenceKeys.password)
        let tokenRaw = preferences.string(forKey: XinghuoPreferenceKeys.token)
        if accountRaw == nil && passwordRaw == nil && tokenRaw == nil {
            return .ok(enabled: enabled, session: XinghuoSession())
        }
        let account = decodeField(accountRaw)
        let password = decodeField(passwordRaw)
        let token = decodeField(tokenRaw)
        if case .storageUnavailable = account { return .storageUnavailable }
        if case .storageUnavailable = password { return .storageUnavailable }
        if case .storageUnavailable = token { return .storageUnavailable }
        guard case .value(let accountValue) = account,
              case .value(_) = password,
              case .value(let tokenValue) = token else {
            return .corrupt
        }
        return .ok(enabled: enabled, session: XinghuoSession(token: tokenValue, account: accountValue))
    }

    private func decodeField(_ raw: String?) -> FieldDecode {
        guard let raw else {
            return .missing
        }
        if raw.isEmpty {
            return .value("")
        }
        do {
            return .value(try secretCipher.decrypt(raw))
        } catch let error as FlashCipherError where error.isKeychainFailure {
            let status = error.keychainStatus ?? -1
            OperationTrace.event(
                logger: logger,
                action: "storage-read",
                category: "database",
                outcome: "failure",
                message: "xinghuo credentials decrypt keychain unavailable status=\(status)"
            )
            return .storageUnavailable
        } catch {
            OperationTrace.failure(logger, error, "星火本地凭据解密失败")
            return .corrupt
        }
    }

    private enum FieldDecode {
        case value(String)
        case missing
        case corrupt
        case storageUnavailable
    }

    private enum AuthDecode {
        case ok(enabled: Bool, session: XinghuoSession)
        case corrupt
        case storageUnavailable
    }
}