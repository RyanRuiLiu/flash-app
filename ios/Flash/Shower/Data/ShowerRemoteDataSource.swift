import Foundation

/// ntu-shower 命令结果信封；`status` 为必填，其余字段缺省为空串。
struct ShowerApiEnvelope: Decodable, Equatable {
    let status: String
    let reasonCode: String
    let terminalMessage: String

    enum CodingKeys: String, CodingKey {
        case status
        case reasonCode = "reason_code"
        case terminalMessage = "terminal_message"
    }

    init(status: String, reasonCode: String = "", terminalMessage: String = "") {
        self.status = status
        self.reasonCode = reasonCode
        self.terminalMessage = terminalMessage
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        status = try container.decode(String.self, forKey: .status)
        reasonCode = try container.decodeIfPresent(String.self, forKey: .reasonCode) ?? ""
        terminalMessage = try container.decodeIfPresent(String.self, forKey: .terminalMessage) ?? ""
    }

    var isOk: Bool {
        status == ShowerApiConfig.statusOk
    }

    /// Toast 文案：terminalMessage 归一为单行；为空回落到 fallback。
    func toastText(fallback: String) -> String {
        let primary = Self.normalize(terminalMessage)
        if !primary.isEmpty {
            return primary
        }
        return Self.normalize(fallback)
    }

    static func parse(_ raw: String) throws -> ShowerApiEnvelope {
        try JSONDecoder().decode(ShowerApiEnvelope.self, from: Data(raw.utf8))
    }

    private static func normalize(_ value: String) -> String {
        let replaced = value
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "\n", with: " ")
            .replacingOccurrences(of: "\r", with: " ")
        let components = replaced.components(separatedBy: .whitespacesAndNewlines).filter { !$0.isEmpty }
        return components.joined(separator: " ")
    }
}

/// 解析 problem+json 的 `detail`；解析失败返回 null 并记录日志。
func showerProblemDetail(_ raw: String, logger: FlashLogger) -> String? {
    guard let data = raw.data(using: .utf8) else {
        OperationTrace.failure(logger, nil, "浴室错误详情解析失败")
        return nil
    }
    do {
        let element = try JSONSerialization.jsonObject(with: data)
        guard let object = ShowerJsonSupport.object(element) else { return nil }
        return ShowerJsonSupport.string(object["detail"])
    } catch {
        OperationTrace.failure(logger, error, "浴室错误详情解析失败")
        return nil
    }
}

/// 浴室状态远端数据源：GET 返回原始响应体；POST 返回命令结果或原始响应体。
final class ShowerRemoteDataSource {
    private let logger = FlashLogger(name: "ShowerRemoteDataSource")
    private let baseURL: URL
    private let httpClient: ShowerHTTPClient

    init(
        baseURL: URL = ShowerApiConfig.httpsBaseURL,
        sessionHolder: ShowerAuthSessionHolder? = nil,
        tokenRefresher: ShowerTokenRefresher? = nil,
        urlSession: URLSession? = nil,
        hydrationWaitMs: Int = 3_000,
        requestTimeoutSeconds: TimeInterval = TimeInterval(ShowerApiConfig.commandTimeoutSeconds)
    ) {
        self.baseURL = baseURL
        self.httpClient = ShowerHTTPClient(
            sessionHolder: sessionHolder,
            tokenRefresher: tokenRefresher,
            urlSession: urlSession,
            hydrationWaitMs: hydrationWaitMs,
            requestTimeoutSeconds: requestTimeoutSeconds
        )
    }

    /// 发送 GET 并返回原始响应体；传输与 HTTP 失败抛出错误。
    func getJson(path: String) async throws -> String {
        let request = try buildRequest(path: path, method: "GET")
        let (data, response) = try await httpClient.send(request)
        let raw = String(decoding: data, as: UTF8.self)
        if !(200...299).contains(response.statusCode) {
            throw ShowerBusinessError(
                showerProblemDetail(raw, logger: logger) ?? ShowerApiConfig.networkFailureMessage
            )
        }
        return raw
    }

    /// 发送 GET 并区分 404：2xx 返回响应体，404 返回 nil，其余非 2xx 抛出错误。
    func getJsonOrNotFound(path: String) async throws -> String? {
        let request = try buildRequest(path: path, method: "GET")
        let (data, response) = try await httpClient.send(request)
        let raw = String(decoding: data, as: UTF8.self)
        if response.statusCode == 404 {
            return nil
        }
        if !(200...299).contains(response.statusCode) {
            throw ShowerBusinessError(
                showerProblemDetail(raw, logger: logger) ?? ShowerApiConfig.networkFailureMessage
            )
        }
        return raw
    }

    /// 发送 JSON POST 并解析命令结果信封。
    func postJson(path: String, jsonBody: [String: Any]) async throws -> ShowerApiEnvelope {
        let raw = try await postJsonRaw(path: path, jsonBody: jsonBody)
        return try ShowerApiEnvelope.parse(raw)
    }

    /// 发送 JSON POST 并返回原始响应体。
    func postJsonRaw(path: String, jsonBody: [String: Any]) async throws -> String {
        var request = try buildRequest(path: path, method: "POST")
        request.setValue(ShowerApiConfig.contentTypeJson, forHTTPHeaderField: ShowerApiConfig.headerContentType)
        if jsonBody.isEmpty {
            request.httpBody = Data("{}".utf8)
        } else {
            request.httpBody = try JSONSerialization.data(withJSONObject: jsonBody, options: [])
        }
        let (data, response) = try await httpClient.send(request)
        let raw = String(decoding: data, as: UTF8.self)
        if !(200...299).contains(response.statusCode) {
            throw ShowerBusinessError(
                showerProblemDetail(raw, logger: logger) ?? ShowerApiConfig.networkFailureMessage
            )
        }
        return raw
    }

    /// 水控板：授权出水。
    func waterOpen(doorNo: Int) async throws -> ShowerApiEnvelope {
        try await postJson(
            path: ShowerApiConfig.pathWaterOpen,
            jsonBody: [ShowerApiConfig.fieldDoorNo: doorNo]
        )
    }

    /// 水控板：断水。
    func waterClose(doorNo: Int) async throws -> ShowerApiEnvelope {
        try await postJson(
            path: ShowerApiConfig.pathWaterClose,
            jsonBody: [ShowerApiConfig.fieldDoorNo: doorNo]
        )
    }

    /// 水控板：读板配置与状态（原始 `data.boards[]` 由调用方解析）。
    func waterStatus() async throws -> String {
        try await getJson(path: ShowerApiConfig.pathWaterStatus)
    }

    private func buildRequest(path: String, method: String) throws -> URLRequest {
        if path.hasPrefix("/") {
            throw ShowerBusinessError("path 不得带前导斜杠: \(path)")
        }
        guard let url = URL(string: path, relativeTo: baseURL)?.absoluteURL else {
            throw ShowerBusinessError("无法解析 path: \(path)")
        }
        var request = URLRequest(url: url)
        request.httpMethod = method
        return request
    }
}