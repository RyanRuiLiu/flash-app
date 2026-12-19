import Combine
import Foundation

/// 浴室账号会话内存持有者；负责启动水合门控。
final class ShowerAuthSessionHolder {
    private let lock = NSLock()
    private var current = ShowerAuthSession()
    private var hydrated = false

    var session: ShowerAuthSession {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    func set(_ session: ShowerAuthSession) {
        lock.lock()
        current = session
        lock.unlock()
    }

    func markHydrated() {
        lock.lock()
        hydrated = true
        lock.unlock()
    }

    func isHydrated() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return hydrated
    }

    /// 等待启动水合完成；超时返回 false。
    func awaitHydration(timeoutMs: Int) async -> Bool {
        let deadline = Date().addingTimeInterval(Double(max(timeoutMs, 0)) / 1_000)
        while !isHydrated() && Date() < deadline && !Task.isCancelled {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        return isHydrated()
    }
}

/// 浴室账密组内存持有者。
final class ShowerCredentialsHolder {
    private let lock = NSLock()
    private var current = ShowerCredentials()
    private var hydrated = false

    var credentials: ShowerCredentials {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    func set(_ credentials: ShowerCredentials) {
        lock.lock()
        current = credentials
        lock.unlock()
    }

    func markHydrated() {
        lock.lock()
        hydrated = true
        lock.unlock()
    }

    func isHydrated() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return hydrated
    }
}

/// 浴室账密组本地存储：加密后写入偏好键 `pairs`。
final class ShowerLocalDataSource {
    private let logger = FlashLogger(name: "ShowerLocalDataSource")
    private let preferences: FlashPreferences
    private let credentialsHolder: ShowerCredentialsHolder
    private let secretCipher: FlashSecretCipher
    private var hydrationLogged = false

    let credentials: CurrentValueSubject<ShowerCredentials, Never>

    init(
        preferences: FlashPreferences,
        credentialsHolder: ShowerCredentialsHolder,
        secretCipher: FlashSecretCipher
    ) {
        self.preferences = preferences
        self.credentialsHolder = credentialsHolder
        self.secretCipher = secretCipher
        self.credentials = CurrentValueSubject(credentialsHolder.credentials)
    }

    /// 同步水合：读取并解密本地账密组，损坏时清空并记录日志。
    func hydrate() {
        let loaded: ShowerCredentials
        let raw = preferences.string(forKey: ShowerPreferenceKeys.pairs)
        if let raw {
            switch decryptAndDecodePairs(raw) {
            case .success(let pairs):
                loaded = pairs
            case .storageUnavailable:
                OperationTrace.subEvent(
                    logger,
                    "storage-read",
                    "failure",
                    "shower credential pairs keychain unavailable, keeping local credential pairs"
                )
                loaded = ShowerCredentials()
            case .corrupt:
                OperationTrace.subEvent(
                    logger,
                    "storage-corrupt",
                    "failure",
                    "shower credential pairs corrupt, clearing local credential pairs"
                )
                try? clearCredentials()
                loaded = ShowerCredentials()
            }
        } else {
            loaded = ShowerCredentials()
        }
        publish(loaded)
        credentialsHolder.markHydrated()
        if !hydrationLogged {
            hydrationLogged = true
            OperationTrace.subEvent(
                logger,
                "storage-read",
                "success",
                "shower credential pairs hydrated pairs=\(loaded.pairs.count)"
            )
        }
    }

    /// 保存账密组：空列表删除键，否则加密 JSON 写入。
    func saveCredentials(_ credentials: ShowerCredentials) throws {
        let pairs = credentials.pairs
        let action: String
        if pairs.isEmpty {
            preferences.set(nil, forKey: ShowerPreferenceKeys.pairs)
            action = "storage-delete"
        } else {
            let encoded = try JSONEncoder().encode(pairs)
            let plaintext = String(decoding: encoded, as: UTF8.self)
            let encrypted = try secretCipher.encrypt(plaintext)
            preferences.set(encrypted, forKey: ShowerPreferenceKeys.pairs)
            action = "storage-write"
        }
        publish(credentials)
        OperationTrace.subEvent(
            logger,
            action,
            "success",
            "shower credential pairs stored pairs=\(pairs.count)"
        )
    }

    func clearCredentials() throws {
        try saveCredentials(ShowerCredentials())
    }

    private enum DecodeOutcome {
        case success(ShowerCredentials)
        case corrupt
        case storageUnavailable
    }

    private func decryptAndDecodePairs(_ raw: String) -> DecodeOutcome {
        let plaintext: String
        if raw.isEmpty {
            plaintext = ""
        } else {
            do {
                plaintext = try secretCipher.decrypt(raw)
            } catch let error as FlashCipherError where error.isKeychainFailure {
                let status = error.keychainStatus ?? -1
                OperationTrace.event(
                    logger: logger,
                    action: "storage-read",
                    category: "database",
                    outcome: "failure",
                    message: "shower credentials decrypt keychain unavailable status=\(status)"
                )
                return .storageUnavailable
            } catch {
                OperationTrace.failure(logger, error, "浴室本地凭据解密失败")
                return .corrupt
            }
        }
        do {
            let pairs = try JSONDecoder().decode([ShowerCredentialPair].self, from: Data(plaintext.utf8))
            return .success(ShowerCredentials(pairs: pairs))
        } catch {
            OperationTrace.failure(logger, error, "浴室账号列表解析失败")
            return .corrupt
        }
    }

    private func publish(_ credentials: ShowerCredentials) {
        credentialsHolder.set(credentials)
        self.credentials.send(credentials)
    }
}

/// 浴室账号会话本地存储：加密后写入偏好键 `auth_session`。
final class ShowerAuthLocalDataSource {
    private let logger = FlashLogger(name: "ShowerAuthLocalDataSource")
    private let preferences: FlashPreferences
    private let sessionHolder: ShowerAuthSessionHolder
    private let secretCipher: FlashSecretCipher
    private var hydrationLogged = false

    let session: CurrentValueSubject<ShowerAuthSession, Never>

    init(
        preferences: FlashPreferences,
        sessionHolder: ShowerAuthSessionHolder,
        secretCipher: FlashSecretCipher
    ) {
        self.preferences = preferences
        self.sessionHolder = sessionHolder
        self.secretCipher = secretCipher
        self.session = CurrentValueSubject(sessionHolder.session)
    }

    /// 同步水合：读取并解密本地会话，损坏或未登录时清空并记录日志。
    func hydrate() {
        let loaded: ShowerAuthSession
        let raw = preferences.string(forKey: ShowerPreferenceKeys.authSession)
        if let raw {
            switch decryptAndDecodeSession(raw) {
            case .success(let session):
                loaded = session
            case .storageUnavailable:
                OperationTrace.subEvent(
                    logger,
                    "storage-read",
                    "failure",
                    "shower auth session keychain unavailable, keeping local session"
                )
                loaded = ShowerAuthSession()
            case .corrupt:
                OperationTrace.subEvent(
                    logger,
                    "storage-corrupt",
                    "failure",
                    "shower auth session corrupt, clearing local session"
                )
                try? clearSession()
                loaded = ShowerAuthSession()
            }
        } else {
            loaded = ShowerAuthSession()
        }
        publish(loaded)
        sessionHolder.markHydrated()
        if !hydrationLogged {
            hydrationLogged = true
            OperationTrace.subEvent(
                logger,
                "storage-read",
                "success",
                "shower auth session hydrated loggedIn=\(loaded.isLoggedIn) user=\(loaded.username)"
            )
        }
    }

    /// 保存会话：有效会话加密 JSON 写入，否则删除键并发布空会话。
    func saveSession(_ session: ShowerAuthSession) throws {
        let published = session.isLoggedIn ? session : ShowerAuthSession()
        let action: String
        if published.isLoggedIn {
            let encoded = try JSONEncoder().encode(published)
            let plaintext = String(decoding: encoded, as: UTF8.self)
            let encrypted = try secretCipher.encrypt(plaintext)
            preferences.set(encrypted, forKey: ShowerPreferenceKeys.authSession)
            action = "storage-write"
        } else {
            preferences.set(nil, forKey: ShowerPreferenceKeys.authSession)
            action = "storage-delete"
        }
        publish(published)
        OperationTrace.subEvent(
            logger,
            action,
            "success",
            "shower auth session stored loggedIn=\(published.isLoggedIn) user=\(published.username)"
        )
    }

    func clearSession() throws {
        try saveSession(ShowerAuthSession())
    }

    private enum DecodeOutcome {
        case success(ShowerAuthSession)
        case corrupt
        case storageUnavailable
    }

    private func decryptAndDecodeSession(_ raw: String) -> DecodeOutcome {
        let plaintext: String
        if raw.isEmpty {
            plaintext = ""
        } else {
            do {
                plaintext = try secretCipher.decrypt(raw)
            } catch let error as FlashCipherError where error.isKeychainFailure {
                let status = error.keychainStatus ?? -1
                OperationTrace.event(
                    logger: logger,
                    action: "storage-read",
                    category: "database",
                    outcome: "failure",
                    message: "shower auth session decrypt keychain unavailable status=\(status)"
                )
                return .storageUnavailable
            } catch {
                OperationTrace.failure(logger, error, "浴室本地会话解密失败")
                return .corrupt
            }
        }
        do {
            let session = try JSONDecoder().decode(ShowerAuthSession.self, from: Data(plaintext.utf8))
            guard session.isLoggedIn else { return .corrupt }
            return .success(session)
        } catch {
            OperationTrace.failure(logger, error, "浴室账号会话解析失败")
            return .corrupt
        }
    }

    private func publish(_ session: ShowerAuthSession) {
        sessionHolder.set(session)
        self.session.send(session)
    }
}