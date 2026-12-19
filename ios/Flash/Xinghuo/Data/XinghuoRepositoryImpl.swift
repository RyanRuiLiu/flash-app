import Foundation

/// 星火助手仓库实现：本地登录信息 SSOT 与远端登录、会话续期。
final class XinghuoRepositoryImpl: XinghuoRepository {
    private let logger = FlashLogger(name: "XinghuoRepositoryImpl")
    private let local: XinghuoLocalDataSource
    private let remote: XinghuoRemoteDataSource
    private let sessionHolder: XinghuoSessionHolder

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
        try local.saveLogin(
            session: XinghuoSession(token: token, account: trimmedAccount),
            password: password
        )
    }

    func logout() throws {
        try local.clearAuth()
    }

    func ensureSessionToken() async throws -> String {
        let current = sessionHolder.session.token
        if current.trimmedNonBlank != nil {
            return current
        }
        guard let credentials = local.storedCredentials() else {
            throw XinghuoError.business(Self.notLoggedInMessage)
        }
        return try await OperationTrace.run(logger: logger, action: "xinghuo-token-refresh") {
            do {
                try await self.login(account: credentials.account, password: credentials.password)
                let token = self.sessionHolder.session.token
                OperationTrace.success(self.logger, "xinghuo token refreshed")
                return token
            } catch {
                OperationTrace.failure(self.logger, error, "xinghuo token refresh failed")
                throw error
            }
        }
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