import Foundation
import XCTest
@testable import Flash

/// 透传加密器：加前缀标记密文，供星火测试断言落盘值非明文。
final class XinghuoPassThroughCipher: FlashSecretCipher {
    static let prefix = "enc:"

    func encrypt(_ plaintext: String) throws -> String {
        Self.prefix + plaintext
    }

    func decrypt(_ ciphertext: String) throws -> String {
        guard ciphertext.hasPrefix(Self.prefix) else {
            throw FlashCipherError.invalidCiphertext
        }
        return String(ciphertext.dropFirst(Self.prefix.count))
    }
}

/// 密钥链不可用替身：解密统一抛出 keychain 错误，用于验证水合不清空本地存储。
final class KeychainUnavailableCipher: FlashSecretCipher {
    enum Unsupported: Error {
        case encrypt
    }

    func encrypt(_ plaintext: String) throws -> String {
        throw Unsupported.encrypt
    }

    func decrypt(_ ciphertext: String) throws -> String {
        throw FlashCipherError.keychain(-34018)
    }
}

/// 构造指向 URLProtocol 桩的星火远端数据源。
func makeXinghuoStubRemote(holder: XinghuoSessionHolder) -> XinghuoRemoteDataSource {
    let client = XinghuoApiClient(
        baseURL: URL(string: "https://xinghuo.test/")!,
        sessionHolder: holder,
        urlSession: StubURLProtocol.makeSession()
    )
    return XinghuoRemoteDataSource(api: client)
}

/// 从记录的请求体解析 JSON 对象。
func xinghuoRequestBody(_ request: URLRequest?) throws -> [String: Any] {
    let body = try XCTUnwrap(request?.httpBody)
    return try XCTUnwrap(JSONSerialization.jsonObject(with: body) as? [String: Any])
}