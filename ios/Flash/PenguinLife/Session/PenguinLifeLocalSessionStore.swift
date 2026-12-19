import Foundation

/// 会话本地持久化：token/phone 经 `FlashSecretCipher` 加密落盘，
/// 读取时同步 `PenguinLifeSessionHolder`；密文损坏清空会话。
final class PenguinLifeLocalSessionStore {
    private let logger = FlashLogger(name: "PenguinLifeLocalSessionStore")
    private let preferences: FlashPreferences
    private let sessionHolder: PenguinLifeSessionHolder
    private let secretCipher: FlashSecretCipher
    private var hydrationLogged = false

    init(
        preferences: FlashPreferences,
        sessionHolder: PenguinLifeSessionHolder,
        secretCipher: FlashSecretCipher
    ) {
        self.preferences = preferences
        self.sessionHolder = sessionHolder
        self.secretCipher = secretCipher
    }

    /// 用磁盘偏好同步内存会话；密文损坏时清空会话，密钥链暂不可用时保留磁盘数据并按空会话运行。
    func hydrate() {
        switch decodeSession() {
        case .corrupt:
            OperationTrace.subEvent(
                logger,
                "storage-corrupt",
                "failure",
                "session cipher corrupt, clearing local session"
            )
            try? clearSession()
        case .storageUnavailable:
            OperationTrace.subEvent(
                logger,
                "storage-read",
                "failure",
                "session cipher unavailable, keeping stored session"
            )
            publishSession(PenguinLifeSession())
        case .ok(let session):
            publishSession(session)
        }
        sessionHolder.markHydrated()
        if !hydrationLogged {
            hydrationLogged = true
            OperationTrace.event(
                logger: logger,
                action: "storage-read",
                category: "database",
                outcome: "success",
                message: "session hydrated loggedIn=\(sessionHolder.session.isLoggedIn)"
            )
        }
    }

    func saveSession(_ session: PenguinLifeSession) throws {
        preferences.set(try encryptField(session.token), forKey: Self.tokenKey)
        preferences.set(try encryptField(session.phone), forKey: Self.phoneKey)
        publishSession(session)
        if !session.token.isEmpty {
            OperationTrace.subEvent(logger, "storage-write", "success", "session stored")
        }
    }

    func clearSession() throws {
        try saveSession(PenguinLifeSession())
        OperationTrace.subEvent(logger, "storage-delete", "success", "session cleared")
    }

    private func publishSession(_ session: PenguinLifeSession) {
        sessionHolder.set(session)
    }

    private func encryptField(_ plaintext: String) throws -> String {
        if plaintext.isEmpty {
            return ""
        }
        return try secretCipher.encrypt(plaintext)
    }

    private func decodeField(_ raw: String?) -> FieldDecode {
        guard let raw, !raw.isEmpty else {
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
                message: "session decrypt keychain unavailable status=\(status)"
            )
            return .storageUnavailable
        } catch {
            OperationTrace.failure(logger, error, "胖乖本地会话解密失败")
            return .corrupt
        }
    }

    private func decodeSession() -> SessionDecode {
        let tokenResult = decodeField(preferences.string(forKey: Self.tokenKey))
        let phoneResult = decodeField(preferences.string(forKey: Self.phoneKey))
        if case .storageUnavailable = tokenResult { return .storageUnavailable }
        if case .storageUnavailable = phoneResult { return .storageUnavailable }
        guard case .value(let token) = tokenResult, case .value(let phone) = phoneResult else {
            return .corrupt
        }
        return .ok(PenguinLifeSession(token: token, phone: phone))
    }

    private enum FieldDecode {
        case value(String)
        case corrupt
        case storageUnavailable
    }

    private enum SessionDecode {
        case ok(PenguinLifeSession)
        case corrupt
        case storageUnavailable
    }

    private static let tokenKey = "penguinlife_session_token"
    private static let phoneKey = "penguinlife_session_phone"
}