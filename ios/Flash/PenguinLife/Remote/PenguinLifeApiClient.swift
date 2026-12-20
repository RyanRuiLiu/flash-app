import Foundation

/// 支付链会话 token 覆盖：随请求上下文传入，传输层据此替换 sign/orderRiskSign 明文与 Authorization，
/// body token 由远端数据源覆盖。
struct PenguinLifeTokenOverride {
    let token: String
}

/// 开阀/下单风控上下文：随请求上下文传入，触发风控头附加。
struct PenguinLifeOrderRisk {
    let imei: String
    let lat: String
    let lng: String
    var categoryCode: String = PenguinLifeApiConfig.categoryCodeWaterDispenser
}

/// 单次请求的附加上下文。
struct PenguinLifeRequestContext {
    var tokenOverride: PenguinLifeTokenOverride?
    var orderRisk: PenguinLifeOrderRisk?

    static let none = PenguinLifeRequestContext()
}

/// 会话 token 提供方：传输层在无 token 覆盖时向会话层获取当前 token。
protocol PenguinLifeSessionProviding: AnyObject {
    /// 返回当前会话 token；未登录返回空串。
    func authorizationToken() async -> String
}

/// 胖乖生活网关 HTTP 客户端：全表单 POST，自动附加官方 App 鉴权头并计算 sign，响应解析为统一信封。
final class PenguinLifeApiClient {
    private let baseURL: URL
    private let signCalculator: PenguinLifeSignCalculator
    private let sessionProvider: PenguinLifeSessionProviding
    private let phoneBrand: () -> String
    private let clock: () -> Int64
    private let urlSession: URLSession
    private let logger = FlashLogger(name: "PenguinLifeApiClient")

    init(
        baseURL: URL = URL(string: PenguinLifeApiConfig.baseURL)!,
        signCalculator: PenguinLifeSignCalculator = PenguinLifeSignCalculator(),
        sessionProvider: PenguinLifeSessionProviding,
        phoneBrand: @escaping () -> String,
        clock: @escaping () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) },
        urlSession: URLSession? = nil
    ) {
        self.baseURL = baseURL
        self.signCalculator = signCalculator
        self.sessionProvider = sessionProvider
        self.phoneBrand = phoneBrand
        self.clock = clock
        if let urlSession {
            self.urlSession = urlSession
        } else {
            let configuration = URLSessionConfiguration.default
            configuration.timeoutIntervalForRequest = 15
            configuration.timeoutIntervalForResource = 30
            configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
            FlashNetworkPolicy.apply(to: configuration)
            self.urlSession = URLSession(configuration: configuration)
        }
    }

    /// 发送表单请求并解析信封；传输失败与不可解析响应统一映射为 `PenguinLifeError.network`。
    func post(
        path: String,
        fields: [String: String] = [:],
        context: PenguinLifeRequestContext = .none
    ) async throws -> PenguinLifeApiEnvelope {
        let encodedPath = "/" + path
        let token: String
        if let override = context.tokenOverride {
            token = override.token
        } else {
            token = await sessionProvider.authorizationToken()
        }
        let timestamp = String(clock())
        let sign = signCalculator.sign(encodedPath: encodedPath, token: token, timestamp: timestamp)
        var request = URLRequest(url: baseURL.appendingPathComponent(path))
        request.httpMethod = "POST"
        request.setValue(PenguinLifeApiConfig.version, forHTTPHeaderField: PenguinLifeApiConfig.headerVersion)
        request.setValue(PenguinLifeApiConfig.channel, forHTTPHeaderField: PenguinLifeApiConfig.headerChannel)
        request.setValue(timestamp, forHTTPHeaderField: PenguinLifeApiConfig.headerTimestamp)
        request.setValue(sign, forHTTPHeaderField: PenguinLifeApiConfig.headerSign)
        request.setValue(PenguinLifeApiConfig.userAgent, forHTTPHeaderField: PenguinLifeApiConfig.headerUserAgent)
        request.setValue(PenguinLifeApiConfig.contentType, forHTTPHeaderField: PenguinLifeApiConfig.headerContentType)
        request.setValue(phoneBrand(), forHTTPHeaderField: PenguinLifeApiConfig.headerPhoneBrand)
        if !token.isEmpty {
            request.setValue(token, forHTTPHeaderField: PenguinLifeApiConfig.headerAuthorization)
        }
        if let risk = context.orderRisk {
            let riskSign = signCalculator.orderRiskSign(
                token: token,
                timestamp: timestamp,
                imei: risk.imei,
                lat: risk.lat,
                lng: risk.lng,
                categoryCode: risk.categoryCode,
                encodedPath: encodedPath
            )
            request.setValue(risk.imei, forHTTPHeaderField: PenguinLifeApiConfig.headerImei)
            request.setValue(risk.categoryCode, forHTTPHeaderField: PenguinLifeApiConfig.headerCategoryCode)
            request.setValue(risk.lat, forHTTPHeaderField: PenguinLifeApiConfig.headerLat)
            request.setValue(risk.lng, forHTTPHeaderField: PenguinLifeApiConfig.headerLng)
            request.setValue(riskSign, forHTTPHeaderField: PenguinLifeApiConfig.headerOrderRiskSign)
            request.setValue(timestamp, forHTTPHeaderField: PenguinLifeApiConfig.headerOrderRiskTimestamp)
        }
        request.httpBody = Self.formEncode(fields)
        OperationTrace.event(
            logger: logger,
            action: "http-request",
            category: "network",
            outcome: nil,
            message: "POST \(encodedPath) fields=\(fields.keys.sorted().joined(separator: ","))"
        )
        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await urlSession.data(for: request)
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
                message: "POST \(encodedPath) transport failure: \(OperationTrace.describe(error))"
            )
            throw PenguinLifeError.network(OperationTrace.describe(error))
        }
        if let httpResponse = response as? HTTPURLResponse,
           !(200...299).contains(httpResponse.statusCode) {
            OperationTrace.event(
                logger: logger,
                action: "http-request",
                category: "network",
                outcome: "failure",
                message: "POST \(encodedPath) http status=\(httpResponse.statusCode)"
            )
            throw PenguinLifeError.network("HTTP \(httpResponse.statusCode)")
        }
        do {
            return try PenguinLifeJson.decode(PenguinLifeApiEnvelope.self, from: data)
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "http-request",
                category: "network",
                outcome: "failure",
                message: "POST \(encodedPath) envelope decode failure"
            )
            throw PenguinLifeError.network("响应解析失败")
        }
    }

    /// 表单编码：与 OkHttp `FormBody` 一致，仅保留非保留字符，其余按 UTF-8 百分号编码。
    static func formEncode(_ fields: [String: String]) -> Data {
        let allowed = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._*")
        let pairs = fields.keys.sorted().map { key -> String in
            let encodedKey = key.addingPercentEncoding(withAllowedCharacters: allowed) ?? key
            let encodedValue = (fields[key] ?? "").addingPercentEncoding(withAllowedCharacters: allowed) ?? ""
            return "\(encodedKey)=\(encodedValue)"
        }
        return Data(pairs.joined(separator: "&").utf8)
    }
}