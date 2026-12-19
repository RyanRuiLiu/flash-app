import Foundation

/// 星火助手 HTTP 客户端：JSON 请求、Bearer 鉴权头注入与信封解析。
final class XinghuoApiClient {
    private let baseURL: URL
    private let authInterceptor: XinghuoAuthInterceptor
    private let urlSession: URLSession
    private let logger = FlashLogger(name: "XinghuoApiClient")
    private let encoder = JSONEncoder()

    init(
        baseURL: URL = URL(string: XinghuoApiConfig.baseURL)!,
        sessionHolder: XinghuoSessionHolder,
        urlSession: URLSession? = nil
    ) {
        self.baseURL = baseURL
        self.authInterceptor = XinghuoAuthInterceptor(sessionHolder: sessionHolder)
        if let urlSession {
            self.urlSession = urlSession
        } else {
            let configuration = URLSessionConfiguration.default
            configuration.timeoutIntervalForRequest = Self.commandTimeoutSeconds
            configuration.timeoutIntervalForResource = Self.commandTimeoutSeconds
            configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
            configuration.httpShouldSetCookies = false
            configuration.httpCookieStorage = nil
            self.urlSession = URLSession(configuration: configuration)
        }
    }

    /// 账密登录换取会话。
    func login(account: String, password: String) async throws -> XinghuoEnvelope {
        return try await post(
            path: XinghuoApiConfig.pathLogin,
            body: XinghuoLoginRequest(account: account, password: password)
        )
    }

    /// 常用设备清单。
    func machineList() async throws -> XinghuoEnvelope {
        let request = makeRequest(path: XinghuoApiConfig.pathMachineList, method: "GET", bodyData: nil)
        return try await send(request: request)
    }

    /// 唤醒绑定设备，换取会话对象。
    func machineSelect(id: Int64) async throws -> XinghuoEnvelope {
        return try await post(
            path: XinghuoApiConfig.pathMachineSelect,
            body: XinghuoMachineSelectRequest(id: id)
        )
    }

    /// 绑定（或幂等更新）常用设备，返回绑定条目。
    func machineBind(request: XinghuoMachineBindRequest) async throws -> XinghuoEnvelope {
        return try await post(path: XinghuoApiConfig.pathMachineBind, body: request)
    }

    private func post<Body: Encodable>(path: String, body: Body) async throws -> XinghuoEnvelope {
        let bodyData: Data
        do {
            bodyData = try encoder.encode(body)
        } catch {
            throw XinghuoError.network("请求编码失败")
        }
        let request = makeRequest(path: path, method: "POST", bodyData: bodyData)
        return try await send(request: request)
    }

    private func makeRequest(path: String, method: String, bodyData: Data?) -> URLRequest {
        var request = URLRequest(url: baseURL.appendingPathComponent(path))
        request.httpMethod = method
        if let bodyData {
            request.setValue(XinghuoApiConfig.contentTypeJson, forHTTPHeaderField: XinghuoApiConfig.headerContentType)
            request.httpBody = bodyData
        }
        return request
    }

    private func send(request: URLRequest) async throws -> XinghuoEnvelope {
        let signed = await authInterceptor.authorize(request)
        let path = signed.url?.path ?? ""
        let method = signed.httpMethod ?? "POST"
        OperationTrace.event(
            logger: logger,
            action: "http-request",
            category: "network",
            outcome: nil,
            message: "\(method) \(path)"
        )
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await urlSession.data(for: signed)
        } catch let urlError as URLError where urlError.code == .cancelled {
            throw CancellationError()
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "http-request",
                category: "network",
                outcome: "failure",
                message: "\(method) \(path) transport failure: \(OperationTrace.describe(error))"
            )
            throw XinghuoError.network(OperationTrace.describe(error))
        }
        if let httpResponse = response as? HTTPURLResponse,
           !(200...299).contains(httpResponse.statusCode) {
            OperationTrace.event(
                logger: logger,
                action: "http-request",
                category: "network",
                outcome: "failure",
                message: "\(method) \(path) http status=\(httpResponse.statusCode)"
            )
            if httpResponse.statusCode == 401 {
                let serverMessage = (try? JSONDecoder().decode(XinghuoEnvelope.self, from: data))?.msg
                return XinghuoEnvelope(
                    code: XinghuoEnvelope.codeUnauthorized,
                    msg: serverMessage?.trimmedNonBlank ?? "登录已失效",
                    data: nil
                )
            }
            throw XinghuoError.network("HTTP \(httpResponse.statusCode)")
        }
        do {
            return try JSONDecoder().decode(XinghuoEnvelope.self, from: data)
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "http-request",
                category: "network",
                outcome: "failure",
                message: "\(method) \(path) envelope decode failure"
            )
            throw XinghuoError.network("响应解析失败")
        }
    }

    private static let commandTimeoutSeconds: TimeInterval = 10
}