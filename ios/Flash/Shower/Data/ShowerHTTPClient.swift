import Foundation

/// 令牌刷新器：业务请求返回 401 时触发会话刷新。
protocol ShowerTokenRefresher: AnyObject {
    func refreshSession(failedAccessToken: String) async -> ShowerAuthSession?
}

/// 浴室 HTTP 客户端：统一注入 Bearer 令牌，并对携带令牌的首次 401 刷新后重试一次。
final class ShowerHTTPClient {
    private let logger = FlashLogger(name: "ShowerAuthInterceptor")
    private let sessionHolder: ShowerAuthSessionHolder?
    private let tokenRefresher: ShowerTokenRefresher?
    private let hydrationWaitMs: Int
    private let urlSession: URLSession

    init(
        sessionHolder: ShowerAuthSessionHolder? = nil,
        tokenRefresher: ShowerTokenRefresher? = nil,
        urlSession: URLSession? = nil,
        hydrationWaitMs: Int = 3_000,
        requestTimeoutSeconds: TimeInterval = TimeInterval(ShowerApiConfig.commandTimeoutSeconds)
    ) {
        self.sessionHolder = sessionHolder
        self.tokenRefresher = tokenRefresher
        self.hydrationWaitMs = hydrationWaitMs
        if let urlSession {
            self.urlSession = urlSession
        } else {
            let configuration = URLSessionConfiguration.default
            configuration.timeoutIntervalForRequest = requestTimeoutSeconds
            configuration.timeoutIntervalForResource = requestTimeoutSeconds
            configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
            FlashNetworkPolicy.apply(to: configuration)
            self.urlSession = URLSession(configuration: configuration)
        }
    }

    /// 发送请求：若配置了会话持有者，等待启动水合（最多 3 秒）后注入 Bearer 令牌。
    func send(_ request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        let signed = await sign(request)
        return try await sendWithRetry(signed, retried: false)
    }

    private func sign(_ request: URLRequest) async -> URLRequest {
        guard let sessionHolder else { return request }
        let hydrated = await sessionHolder.awaitHydration(timeoutMs: hydrationWaitMs)
        if !hydrated {
            OperationTrace.event(
                logger: logger,
                action: "http-auth",
                category: "network",
                outcome: "failure",
                message: "shower auth session hydration timeout, request sent with in-memory session"
            )
        }
        let token = sessionHolder.session.accessToken.trimmedNonBlank
        guard let token else { return request }
        var signed = request
        signed.setValue(ShowerApiConfig.authBearerPrefix + token, forHTTPHeaderField: ShowerApiConfig.headerAuthorization)
        return signed
    }

    private func sendWithRetry(_ request: URLRequest, retried: Bool) async throws -> (Data, HTTPURLResponse) {
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await urlSession.data(for: request)
        } catch let error as URLError where error.code == .cancelled {
            throw CancellationError()
        }
        guard let http = response as? HTTPURLResponse else {
            throw URLError(.badServerResponse)
        }
        if http.statusCode == 401,
           !retried,
           let refresher = tokenRefresher,
           let authorization = request.value(forHTTPHeaderField: ShowerApiConfig.headerAuthorization) {
            let failedToken = bearerToken(from: authorization)
            if !failedToken.isEmpty,
               let refreshed = await refresher.refreshSession(failedAccessToken: failedToken) {
                var retryRequest = request
                retryRequest.setValue(
                    ShowerApiConfig.authBearerPrefix + refreshed.accessToken,
                    forHTTPHeaderField: ShowerApiConfig.headerAuthorization
                )
                return try await sendWithRetry(retryRequest, retried: true)
            }
        }
        return (data, http)
    }

    private func bearerToken(from authorization: String) -> String {
        var value = authorization
        if value.hasPrefix(ShowerApiConfig.authBearerPrefix) {
            value.removeFirst(ShowerApiConfig.authBearerPrefix.count)
        }
        return value.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}