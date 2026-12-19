import CryptoKit
import Foundation

/// 胖乖生活官方 App SHA-256 签名（小写 hex）。默认密钥取 `PenguinLifeApiConfig.appSecret`。
///
/// 登录组请求（空 token）仍计算 sign。
struct PenguinLifeSignCalculator {
    private let appSecret: String

    init(appSecret: String = PenguinLifeApiConfig.appSecret) {
        self.appSecret = appSecret
    }

    /// 计算请求签名。
    ///
    /// 明文：`appSecret=&channel=android_app&timestamp=&token=&version=&/<path>`
    ///
    /// - Parameters:
    ///   - encodedPath: URL 编码路径，须以 `/` 开头。
    ///   - token: 会话 token；未登录传空串。
    ///   - timestamp: 与 Header `timestamp` 相同的毫秒时间戳字符串。
    func sign(encodedPath: String, token: String, timestamp: String) -> String {
        let path = Self.normalizeEncodedPath(encodedPath)
        let raw =
            "appSecret=\(appSecret)"
            + "&channel=\(PenguinLifeApiConfig.channel)"
            + "&timestamp=\(timestamp)"
            + "&token=\(token)"
            + "&version=\(PenguinLifeApiConfig.version)"
            + "&\(path)"
        return Self.sha256HexLowercase(raw)
    }

    /// 开阀/下单风控专用 `orderRiskSign`（与 Header lat/lng/imei 同一组字符串）。
    ///
    /// 明文：`appSecret=&categoryCode=&channel=&imei=&lat=&lng=&timestamp=&token=&version=&/<path>`
    func orderRiskSign(
        token: String,
        timestamp: String,
        imei: String,
        lat: String,
        lng: String,
        categoryCode: String = PenguinLifeApiConfig.categoryCodeWaterDispenser,
        encodedPath: String = "/\(PenguinLifeApiConfig.pathGoodsWaterUnlock)"
    ) -> String {
        let path = Self.normalizeEncodedPath(encodedPath)
        let raw =
            "appSecret=\(appSecret)"
            + "&categoryCode=\(categoryCode)"
            + "&channel=\(PenguinLifeApiConfig.channel)"
            + "&imei=\(imei)"
            + "&lat=\(lat)"
            + "&lng=\(lng)"
            + "&timestamp=\(timestamp)"
            + "&token=\(token)"
            + "&version=\(PenguinLifeApiConfig.version)"
            + "&\(path)"
        return Self.sha256HexLowercase(raw)
    }

    private static func normalizeEncodedPath(_ encodedPath: String) -> String {
        encodedPath.hasPrefix("/") ? encodedPath : "/\(encodedPath)"
    }

    private static func sha256HexLowercase(_ value: String) -> String {
        let digest = SHA256.hash(data: Data(value.utf8))
        return digest.map { String(format: "%02x", $0) }.joined()
    }
}