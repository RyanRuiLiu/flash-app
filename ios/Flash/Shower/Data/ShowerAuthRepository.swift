import Combine
import Foundation

/// 浴室模块账号认证入口（授权码 + PKCE 公共客户端）。
protocol ShowerAuthRepository: AnyObject {
    /// 当前已持久化的账号会话。
    var session: CurrentValueSubject<ShowerAuthSession, Never> { get }

    /// 认证流程产生的一次性用户消息（Toast 通道）。
    var messages: PassthroughSubject<String, Never> { get }

    /// 生成授权请求地址并记录本次流程的 state 与 PKCE verifier；由界面交给系统浏览器打开。
    func beginAuthorization() -> Result<String, Error>

    /// 处理系统浏览器回跳地址；仅接受已登记的回跳地址，并校验 RFC 9207 `iss` 与 state。
    func handleAuthorizationRedirect(url: URL)

    /// 清除本地会话并撤销远端刷新令牌；本地清除完成即返回。
    func logout() async throws

    /// 使用失败请求携带的访问令牌换取新令牌；返回当前可用会话，刷新失败返回 nil。
    func refreshSession(failedAccessToken: String) async -> ShowerAuthSession?
}

/// 浴室账号认证实现：授权码 + PKCE 登录、令牌轮换刷新与本地会话持久化。
final class ShowerAuthRepositoryImpl: ShowerAuthRepository, ShowerTokenRefresher {
    static let loginSuccessMessage = "登录成功"
    static let loginFailedMessage = "登录失败，请重试"
    static let loginExpiredMessage = "登录请求已失效，请重新登录"
    static let sessionExpiredMessage = "登录已失效，请重新登录"

    private struct PendingAuthorization {
        let state: String
        let codeVerifier: String
        let authorizationGeneration: Int64
    }

    private let logger = FlashLogger(name: "ShowerAuthRepositoryImpl")
    private let localDataSource: ShowerAuthLocalDataSource
    private let remoteDataSource: ShowerAuthRemoteDataSource

    let session: CurrentValueSubject<ShowerAuthSession, Never>
    let messages = PassthroughSubject<String, Never>()

    private let lock = NSLock()
    private var pendingAuthorization: PendingAuthorization?
    private var authorizationGeneration: Int64 = 0
    private var sessionGeneration: Int64 = 0
    private let refreshMutex = ShowerAsyncMutex()
    private let commitMutex = ShowerAsyncMutex()

    init(localDataSource: ShowerAuthLocalDataSource, remoteDataSource: ShowerAuthRemoteDataSource) {
        self.localDataSource = localDataSource
        self.remoteDataSource = remoteDataSource
        self.session = localDataSource.session
    }

    func beginAuthorization() -> Result<String, Error> {
        do {
            let codeVerifier = ShowerPkce.newCodeVerifier()
            let state = ShowerPkce.newState()
            lock.lock()
            authorizationGeneration += 1
            let generation = authorizationGeneration
            pendingAuthorization = PendingAuthorization(
                state: state,
                codeVerifier: codeVerifier,
                authorizationGeneration: generation
            )
            lock.unlock()
            return .success(try buildAuthorizationURL(state: state, codeVerifier: codeVerifier))
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-authorize",
                category: "process",
                outcome: "failure",
                message: "shower authorization request build failed"
            )
            return .failure(error)
        }
    }

    func handleAuthorizationRedirect(url: URL) {
        guard ShowerAuthConfig.matchesRedirectUri(url) else {
            return
        }
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func query(_ name: String) -> String? {
            items.first { $0.name == name }?.value
        }
        if query(ShowerAuthConfig.paramIssuer) != ShowerAuthConfig.issuerID {
            invalidatePendingAuthorization()
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-callback",
                category: "process",
                outcome: "failure",
                message: "shower authorization callback rejected: issuer mismatch"
            )
            emitMessage(Self.loginFailedMessage)
            return
        }
        if let error = query(ShowerAuthConfig.paramError), error.trimmedNonBlank != nil {
            invalidatePendingAuthorization()
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-callback",
                category: "process",
                outcome: "failure",
                message: "shower authorization denied error=\(error)"
            )
            emitMessage(Self.loginFailedMessage)
            return
        }
        let state = query(ShowerAuthConfig.paramState) ?? ""
        let code = query(ShowerAuthConfig.paramCode) ?? ""
        lock.lock()
        let pending = pendingAuthorization
        pendingAuthorization = nil
        lock.unlock()
        guard let pending, state == pending.state, code.trimmedNonBlank != nil else {
            lock.lock()
            authorizationGeneration += 1
            lock.unlock()
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-callback",
                category: "process",
                outcome: "failure",
                message: "shower authorization callback rejected: missing or mismatched state"
            )
            emitMessage(Self.loginExpiredMessage)
            return
        }
        Task { [weak self] in
            await self?.completeAuthorization(code: code, pending: pending)
        }
    }

    func logout() async throws {
        invalidatePendingAuthorization()
        let current = session.value
        incrementGeneration()
        try await commitMutex.withLock {
            try self.localDataSource.clearSession()
        }
        if current.refreshToken.trimmedNonBlank != nil {
            let refreshToken = current.refreshToken
            Task { [weak self] in
                guard let self else { return }
                do {
                    try await self.remoteDataSource.revokeRefreshToken(refreshToken)
                    OperationTrace.event(
                        logger: self.logger,
                        action: "shower-auth-revoke",
                        category: "network",
                        outcome: "success",
                        message: "shower refresh token revoked"
                    )
                } catch {
                    OperationTrace.event(
                        logger: self.logger,
                        action: "shower-auth-revoke",
                        category: "network",
                        outcome: "failure",
                        message: "shower refresh token revoke failed: \(OperationTrace.describe(error))"
                    )
                }
            }
        }
    }

    func refreshSession(failedAccessToken: String) async -> ShowerAuthSession? {
        do {
            return try await refreshMutex.withLock { () async -> ShowerAuthSession? in
                let current = session.value
                if !current.isLoggedIn {
                    return nil
                }
                if current.accessToken != failedAccessToken {
                    return current
                }
                return await self.refreshAndCommit(current: current)
            }
        } catch {
            return nil
        }
    }

    private func refreshAndCommit(current: ShowerAuthSession) async -> ShowerAuthSession? {
        let generation = currentGeneration()
        let token: ShowerAuthToken
        do {
            token = try await remoteDataSource.refreshToken(current.refreshToken)
        } catch let error as ShowerOAuthFailure where error.code == "invalid_grant" {
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-refresh",
                category: "network",
                outcome: "failure",
                message: "shower refresh token rejected: invalid_grant"
            )
            if await clearSessionIfGeneration(generation) {
                emitMessage(Self.sessionExpiredMessage)
            }
            return nil
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-refresh",
                category: "network",
                outcome: "failure",
                message: "shower token refresh failed: \(OperationTrace.describe(error))"
            )
            return nil
        }
        let updated = ShowerAuthSession(
            accessToken: token.accessToken,
            refreshToken: token.refreshToken,
            subject: current.subject,
            username: current.username,
            name: current.name
        )
        if await commitRefreshedSession(generation: generation, updated: updated) {
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-refresh",
                category: "network",
                outcome: "success",
                message: "shower access token refreshed"
            )
            return updated
        }
        return nil
    }

    private func commitRefreshedSession(generation: Int64, updated: ShowerAuthSession) async -> Bool {
        do {
            return try await commitMutex.withLock { () async -> Bool in
                if self.currentGeneration() != generation {
                    return false
                }
                do {
                    try self.localDataSource.saveSession(updated)
                    return true
                } catch {
                    OperationTrace.failure(self.logger, error, "shower refreshed session persist failed")
                    return false
                }
            }
        } catch {
            return false
        }
    }

    private func clearSessionIfGeneration(_ generation: Int64) async -> Bool {
        do {
            return try await commitMutex.withLock { () async -> Bool in
                if self.currentGeneration() != generation {
                    return false
                }
                do {
                    try self.localDataSource.clearSession()
                    return true
                } catch {
                    OperationTrace.failure(self.logger, error, "shower auth session clear failed")
                    return false
                }
            }
        } catch {
            return false
        }
    }

    private func completeAuthorization(code: String, pending: PendingAuthorization) async {
        try? await OperationTrace.run(logger: logger, action: "shower-auth-login", category: "process") {
            let token: ShowerAuthToken
            do {
                token = try await self.remoteDataSource.exchangeAuthorizationCode(
                    code: code,
                    codeVerifier: pending.codeVerifier
                )
            } catch {
                OperationTrace.failure(self.logger, error, "shower authorization code exchange failed")
                if self.isAuthorizationCurrent(pending.authorizationGeneration) {
                    self.emitMessage(Self.loginFailedMessage)
                }
                return
            }
            guard self.isAuthorizationCurrent(pending.authorizationGeneration) else {
                await self.revokeTokenQuietly(token.refreshToken)
                return
            }
            let me: ShowerMe
            do {
                me = try await self.remoteDataSource.fetchMe(accessToken: token.accessToken)
            } catch {
                OperationTrace.failure(self.logger, error, "shower account profile fetch failed")
                await self.revokeTokenQuietly(token.refreshToken)
                if self.isAuthorizationCurrent(pending.authorizationGeneration) {
                    self.emitMessage(Self.loginFailedMessage)
                }
                return
            }
            guard self.isAuthorizationCurrent(pending.authorizationGeneration) else {
                await self.revokeTokenQuietly(token.refreshToken)
                return
            }
            let newSession = ShowerAuthSession(
                accessToken: token.accessToken,
                refreshToken: token.refreshToken,
                subject: me.subject,
                username: me.username,
                name: me.name
            )
            let committed: Bool
            do {
                committed = try await self.commitAuthorizationSession(
                    newSession,
                    authorizationGeneration: pending.authorizationGeneration
                )
            } catch {
                OperationTrace.failure(self.logger, error, "shower auth session persist failed")
                await self.revokeTokenQuietly(token.refreshToken)
                if self.isAuthorizationCurrent(pending.authorizationGeneration) {
                    self.emitMessage(Self.loginFailedMessage)
                }
                return
            }
            guard committed else {
                await self.revokeTokenQuietly(token.refreshToken)
                return
            }
            OperationTrace.success(self.logger, "shower login completed user=\(newSession.username)")
            self.emitMessage(Self.loginSuccessMessage)
        }
    }

    private func commitAuthorizationSession(
        _ newSession: ShowerAuthSession,
        authorizationGeneration: Int64
    ) async throws -> Bool {
        try await commitMutex.withLock {
            guard self.isAuthorizationCurrent(authorizationGeneration) else {
                return false
            }
            try self.localDataSource.saveSession(newSession)
            self.incrementGeneration()
            return true
        }
    }

    private func revokeTokenQuietly(_ refreshToken: String) async {
        do {
            try await remoteDataSource.revokeRefreshToken(refreshToken)
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "shower-auth-revoke",
                category: "network",
                outcome: "failure",
                message: "shower login rollback revoke failed: \(OperationTrace.describe(error))"
            )
        }
    }

    private func buildAuthorizationURL(state: String, codeVerifier: String) throws -> String {
        guard let base = URL(string: ShowerAuthConfig.pathAuthorize, relativeTo: ShowerAuthConfig.issuerURL)?.absoluteURL,
              var components = URLComponents(url: base, resolvingAgainstBaseURL: false) else {
            throw ShowerBusinessError("无法解析授权端点地址")
        }
        components.queryItems = [
            URLQueryItem(name: ShowerAuthConfig.paramResponseType, value: ShowerAuthConfig.responseTypeCode),
            URLQueryItem(name: ShowerAuthConfig.paramClientId, value: ShowerAuthConfig.clientId),
            URLQueryItem(name: ShowerAuthConfig.paramRedirectUri, value: ShowerAuthConfig.redirectURI),
            URLQueryItem(name: ShowerAuthConfig.paramScope, value: ShowerAuthConfig.scope),
            URLQueryItem(name: ShowerAuthConfig.paramState, value: state),
            URLQueryItem(name: ShowerAuthConfig.paramCodeChallenge, value: ShowerPkce.challenge(codeVerifier)),
            URLQueryItem(name: ShowerAuthConfig.paramCodeChallengeMethod, value: ShowerAuthConfig.codeChallengeMethodS256),
            URLQueryItem(name: ShowerAuthConfig.paramResource, value: ShowerAuthConfig.resource),
        ]
        guard let url = components.url else {
            throw ShowerBusinessError("无法解析授权端点地址")
        }
        return url.absoluteString
    }

    private func isAuthorizationCurrent(_ generation: Int64) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return authorizationGeneration == generation
    }

    private func invalidatePendingAuthorization() {
        lock.lock()
        pendingAuthorization = nil
        authorizationGeneration += 1
        lock.unlock()
    }

    private func currentGeneration() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        return sessionGeneration
    }

    private func incrementGeneration() {
        lock.lock()
        sessionGeneration += 1
        lock.unlock()
    }

    private func emitMessage(_ message: String) {
        messages.send(message)
    }
}