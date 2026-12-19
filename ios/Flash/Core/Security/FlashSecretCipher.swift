import CryptoKit
import Foundation
import Security

enum FlashCipherError: Error, LocalizedError {
    case invalidCiphertext
    case keychain(OSStatus)

    var errorDescription: String? {
        switch self {
        case .invalidCiphertext:
            return "密文格式无效"
        case .keychain(let status):
            return "密钥链操作失败：\(status)"
        }
    }
}

/// 敏感字段加解密契约。
protocol FlashSecretCipher {
    func encrypt(_ plaintext: String) throws -> String
    func decrypt(_ ciphertext: String) throws -> String
}

/// 密钥链存储密钥的 AES-256-GCM 实现，密钥按 `keyAlias` 隔离。
///
/// 密文格式：`kc1:` + Base64(combined)；combined 为 12 字节 nonce、密文与 16 字节认证标签。
final class FlashKeychainSecretCipher: FlashSecretCipher {
    private let keyAlias: String
    private let service: String

    init(keyAlias: String, service: String = "com.ryanliu.flash.cipher") {
        self.keyAlias = keyAlias
        self.service = service
    }

    func encrypt(_ plaintext: String) throws -> String {
        let key = try keychainKey()
        let sealed = try AES.GCM.seal(Data(plaintext.utf8), using: key)
        guard let combined = sealed.combined else {
            throw FlashCipherError.invalidCiphertext
        }
        return Self.ciphertextPrefix + combined.base64EncodedString()
    }

    func decrypt(_ ciphertext: String) throws -> String {
        guard ciphertext.hasPrefix(Self.ciphertextPrefix) else {
            throw FlashCipherError.invalidCiphertext
        }
        let encoded = String(ciphertext.dropFirst(Self.ciphertextPrefix.count))
        guard
            let combined = Data(base64Encoded: encoded),
            let box = try? AES.GCM.SealedBox(combined: combined),
            let plaintext = try? AES.GCM.open(box, using: try keychainKey()),
            let text = String(data: plaintext, encoding: .utf8)
        else {
            throw FlashCipherError.invalidCiphertext
        }
        return text
    }

    private func keychainKey() throws -> SymmetricKey {
        if let existing = try loadKeyData() {
            return SymmetricKey(data: existing)
        }
        let generated = SymmetricKey(size: .bits256)
        let data = generated.withUnsafeBytes { Data($0) }
        try storeKeyData(data)
        return generated
    }

    private func loadKeyData() throws -> Data? {
        var query = baseQuery()
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess else {
            throw FlashCipherError.keychain(status)
        }
        return result as? Data
    }

    private func storeKeyData(_ data: Data) throws {
        var query = baseQuery()
        query[kSecValueData as String] = data
        query[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = SecItemAdd(query as CFDictionary, nil)
        if status == errSecDuplicateItem {
            let attributes: [String: Any] = [kSecValueData as String: data]
            let updateStatus = SecItemUpdate(baseQuery() as CFDictionary, attributes as CFDictionary)
            guard updateStatus == errSecSuccess else {
                throw FlashCipherError.keychain(updateStatus)
            }
            return
        }
        guard status == errSecSuccess else {
            throw FlashCipherError.keychain(status)
        }
    }

    private func baseQuery() -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: keyAlias,
        ]
    }

    private static let ciphertextPrefix = "kc1:"
}