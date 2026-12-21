import Foundation
import XCTest
@testable import Flash

/// URLProtocol 桩：按请求顺序返回预置响应，并记录请求头与请求体（表单已解码为可读字节）。
final class StubURLProtocol: URLProtocol {
    struct StubResponse {
        var statusCode: Int = 200
        var body: String
    }

    private static let lock = NSLock()
    private static var queued: [StubResponse] = []
    private static var routed: [String: StubResponse] = [:]
    private static var recorded: [URLRequest] = []

    static func enqueue(_ body: String, statusCode: Int = 200) {
        lock.lock()
        queued.append(StubResponse(statusCode: statusCode, body: body))
        lock.unlock()
    }

    /// 按请求路径预置响应，供并行请求用例避免依赖到达顺序。
    static func enqueue(path: String, body: String, statusCode: Int = 200) {
        lock.lock()
        routed[path] = StubResponse(statusCode: statusCode, body: body)
        lock.unlock()
    }

    static func reset() {
        lock.lock()
        queued.removeAll()
        routed.removeAll()
        recorded.removeAll()
        lock.unlock()
    }

    static var requests: [URLRequest] {
        lock.lock()
        defer { lock.unlock() }
        return recorded
    }

    static var requestCount: Int {
        requests.count
    }

    static func makeSession() -> URLSession {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [StubURLProtocol.self]
        return URLSession(configuration: configuration)
    }

    override class func canInit(with request: URLRequest) -> Bool {
        true
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest {
        request
    }

    override func startLoading() {
        var bodyData = request.httpBody ?? Data()
        if bodyData.isEmpty, let stream = request.httpBodyStream {
            bodyData = Self.readStream(stream)
        }
        var recordedRequest = request
        recordedRequest.httpBody = bodyData
        let response: StubResponse
        Self.lock.lock()
        Self.recorded.append(recordedRequest)
        if let path = request.url?.path, let matched = Self.routed.removeValue(forKey: path) {
            response = matched
        } else if Self.queued.isEmpty {
            response = StubResponse(statusCode: 500, body: "")
        } else {
            response = Self.queued.removeFirst()
        }
        Self.lock.unlock()
        guard let url = request.url,
              let http = HTTPURLResponse(
                  url: url,
                  statusCode: response.statusCode,
                  httpVersion: nil,
                  headerFields: ["Content-Type": "application/json; charset=UTF-8"]
              ) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: http, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(response.body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}

    private static func readStream(_ stream: InputStream) -> Data {
        stream.open()
        defer { stream.close() }
        var data = Data()
        let bufferSize = 4096
        var buffer = [UInt8](repeating: 0, count: bufferSize)
        while stream.hasBytesAvailable {
            let read = stream.read(&buffer, maxLength: bufferSize)
            if read <= 0 { break }
            data.append(buffer, count: read)
        }
        return data
    }
}

extension URLRequest {
    /// 解析 application/x-www-form-urlencoded 请求体。
    func formFields() -> [String: String] {
        guard let body = httpBody, let text = String(data: body, encoding: .utf8) else {
            return [:]
        }
        var fields: [String: String] = [:]
        for pair in text.split(separator: "&") {
            let parts = pair.split(separator: "=", maxSplits: 1).map(String.init)
            guard let first = parts.first else { continue }
            let key = first.removingPercentEncoding ?? first
            let value = parts.count > 1 ? (parts[1].removingPercentEncoding ?? parts[1]) : ""
            fields[key] = value
        }
        return fields
    }
}

/// 构造指向 URLProtocol 桩的胖乖生活远端数据源；会话视为已水合，避免测试等待。
func makeStubPenguinLifeRemote() -> PenguinLifeRemoteDataSource {
    let holder = PenguinLifeSessionHolder()
    holder.markHydrated()
    let client = PenguinLifeApiClient(
        baseURL: URL(string: "https://gateway.test/")!,
        sessionProvider: holder,
        phoneBrand: { "Apple" },
        urlSession: StubURLProtocol.makeSession()
    )
    return PenguinLifeRemoteDataSource(api: client, sessionHolder: holder)
}

/// 测试用偏好存储：独立 UserDefaults 套件，测试结束清理。
func makeTestPreferences(_ suiteName: String) -> FlashPreferences {
    let defaults = UserDefaults(suiteName: suiteName)!
    defaults.removePersistentDomain(forName: suiteName)
    return FlashPreferences(defaults: defaults)
}