import CryptoKit
import Foundation

/// OAuth 2.0 PKCE（S256）随机参数生成。
enum ShowerPkce {
    private static let verifierByteCount = 32
    private static let stateByteCount = 24

    /// 43 字符 base64url 无填充 code_verifier。
    static func newCodeVerifier() -> String {
        base64Url(randomBytes(verifierByteCount))
    }

    /// code_challenge = BASE64URL(SHA256(ASCII(verifier)))，无填充。
    static func challenge(_ verifier: String) -> String {
        let digest = SHA256.hash(data: Data(verifier.utf8))
        return base64Url(Data(digest))
    }

    /// 24 字节随机 state。
    static func newState() -> String {
        base64Url(randomBytes(stateByteCount))
    }

    private static func randomBytes(_ size: Int) -> Data {
        var generator = SystemRandomNumberGenerator()
        var bytes = [UInt8]()
        bytes.reserveCapacity(size)
        for _ in 0..<size {
            bytes.append(UInt8.random(in: UInt8.min...UInt8.max, using: &generator))
        }
        return Data(bytes)
    }

    private static func base64Url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}