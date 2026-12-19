import Foundation

/// 从 Holder 读取 token 并以 `Authorization: Bearer` 注入请求；无 token 匿名发出。
final class XinghuoAuthInterceptor {
    private let logger = FlashLogger(name: "XinghuoAuthInterceptor")
    private let sessionHolder: XinghuoSessionHolder

    init(sessionHolder: XinghuoSessionHolder) {
        self.sessionHolder = sessionHolder
    }

    /// 等待磁盘水合后注入鉴权头；超时按当前内存会话继续并记录事件。
    func authorize(_ request: URLRequest) async -> URLRequest {
        let hydrated = await sessionHolder.awaitHydration(timeoutMs: Self.hydrationWaitMs)
        if !hydrated {
            OperationTrace.event(
                logger: logger,
                action: "http-auth",
                category: "network",
                outcome: "failure",
                message: "xinghuo session hydration timeout, request sent with in-memory session"
            )
        }
        let token = sessionHolder.session.token.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !token.isEmpty else {
            return request
        }
        var signed = request
        signed.setValue(
            XinghuoApiConfig.authBearerPrefix + token,
            forHTTPHeaderField: XinghuoApiConfig.headerAuthorization
        )
        return signed
    }

    private static let hydrationWaitMs = 3_000
}