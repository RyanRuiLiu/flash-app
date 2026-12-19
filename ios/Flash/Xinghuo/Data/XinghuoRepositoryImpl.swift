import Foundation

/// 星火助手仓库实现：本地登录信息 SSOT 与远端登录、会话续期。
final class XinghuoRepositoryImpl: XinghuoRepository {
    private let logger = FlashLogger(name: "XinghuoRepositoryImpl")
    private let local: XinghuoLocalDataSource
    private let remote: XinghuoRemoteDataSource
    private let sessionHolder: XinghuoSessionHolder
    private let authMutex = ShowerAsyncMutex()
    private let stateLock = NSLock()
    private var authGeneration: Int64 = 0

    init(
        local: XinghuoLocalDataSource,
        remote: XinghuoRemoteDataSource,
        sessionHolder: XinghuoSessionHolder
    ) {
        self.local = local
        self.remote = remote
        self.sessionHolder = sessionHolder
    }

    var settings: XinghuoSettingsState {
        local.settings
    }

    func setEnabled(_ enabled: Bool) {
        local.saveEnabled(enabled)
    }

    func login(account: String, password: String) async throws {
        try await authMutex.withLock {
            let generation = nextGeneration()
            try await loginLocked(account: account, password: password, generation: generation)
        }
    }

    func logout() throws {
        stateLock.lock()
        defer { stateLock.unlock() }
        authGeneration += 1
        try local.clearAuth()
    }

    func ensureSessionToken() async throws -> String {
        return try await authMutex.withLock {
            let current = sessionHolder.session.token
            if current.trimmedNonBlank != nil {
                return current
            }
            return try await reloginWithStoredCredentialsLocked()
        }
    }

    func refreshSessionToken() async throws -> String {
        return try await authMutex.withLock {
            return try await reloginWithStoredCredentialsLocked()
        }
    }

    private func reloginWithStoredCredentialsLocked() async throws -> String {
        guard let credentials = local.storedCredentials() else {
            throw XinghuoError.business(Self.notLoggedInMessage)
        }
        return try await OperationTrace.run(logger: logger, action: "xinghuo-token-refresh") {
            let generation = nextGeneration()
            let token = try await loginLocked(
                account: credentials.account,
                password: credentials.password,
                generation: generation
            )
            OperationTrace.success(self.logger, "xinghuo token refreshed")
            return token
        }
    }

    /// 账密登录：成功后持久化登录信息与会话；网络请求期间若发生登出或新的登录，放弃本次提交。
    private func loginLocked(account: String, password: String, generation: Int64) async throws -> String {
        let trimmedAccount = account.trimmingCharacters(in: .whitespacesAndNewlines)
        let loginResult = await remote.login(account: trimmedAccount, password: password)
        let token: String
        switch loginResult {
        case .success(let envelope):
            try envelope.requireOk()
            let decodedToken = decodeToken(envelope)
            guard decodedToken.trimmedNonBlank != nil else {
                throw XinghuoError.business(Self.loginNoTokenMessage)
            }
            token = decodedToken
        case .failure(let error):
            throw error
        }
        return try commitLogin(
            session: XinghuoSession(token: token, account: trimmedAccount),
            password: password,
            generation: generation
        )
    }

    private func commitLogin(session: XinghuoSession, password: String, generation: Int64) throws -> String {
        stateLock.lock()
        defer { stateLock.unlock() }
        guard authGeneration == generation else {
            let current = sessionHolder.session.token
            if current.trimmedNonBlank != nil {
                return current
            }
            throw XinghuoError.business(Self.notLoggedInMessage)
        }
        try local.saveLogin(session: session, password: password)
        return session.token
    }

    private func nextGeneration() -> Int64 {
        stateLock.lock()
        defer { stateLock.unlock() }
        authGeneration += 1
        return authGeneration
    }

    private func decodeToken(_ envelope: XinghuoEnvelope) -> String {
        guard case .object(let payload) = envelope.data,
              let value = payload[XinghuoApiConfig.fieldToken]?.primitiveContent
        else {
            return ""
        }
        return value
    }

    private static let loginNoTokenMessage = "登录失败，请重试"
    private static let notLoggedInMessage = "星火助手未登录"
}