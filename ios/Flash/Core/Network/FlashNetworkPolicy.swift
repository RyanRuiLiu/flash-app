import Foundation

/// 网络并发策略：服务端仅提供 HTTP/1.1，突发多路新连接会触发网关连接超时。
/// 按 `URLSessionConfiguration.httpMaximumConnectionsPerHost` 将每 Host 并发限制为 2，
/// 与 Android 端 OkHttp Dispatcher 的每 Host 并发上限保持一致。
enum FlashNetworkPolicy {
    static let maxHttpConnectionsPerHost = 2

    static func apply(to configuration: URLSessionConfiguration) {
        configuration.httpMaximumConnectionsPerHost = maxHttpConnectionsPerHost
    }
}