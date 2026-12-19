import Foundation

/// 宽松解码：远端字段类型漂移（数字/布尔/字符串混用）时保持可解析。
extension KeyedDecodingContainer {
    func flashRequiredInt64(_ key: K) throws -> Int64 {
        if let value = FlexibleField.int64(self, key) {
            return value
        }
        throw DecodingError.keyNotFound(
            key,
            DecodingError.Context(
                codingPath: codingPath,
                debugDescription: "缺少必填数值字段 \(key.stringValue)"
            )
        )
    }

    func flashRequiredInt(_ key: K) throws -> Int {
        if let value = FlexibleField.int(self, key) {
            return value
        }
        throw DecodingError.keyNotFound(
            key,
            DecodingError.Context(
                codingPath: codingPath,
                debugDescription: "缺少必填数值字段 \(key.stringValue)"
            )
        )
    }

    func flashRequiredString(_ key: K) throws -> String {
        if let value = FlexibleField.string(self, key) {
            return value
        }
        throw DecodingError.keyNotFound(
            key,
            DecodingError.Context(
                codingPath: codingPath,
                debugDescription: "缺少必填文本字段 \(key.stringValue)"
            )
        )
    }

    func flashString(_ key: K) -> String? {
        FlexibleField.string(self, key)
    }

    func flashInt(_ key: K) -> Int? {
        FlexibleField.int(self, key)
    }

    func flashInt64(_ key: K) -> Int64? {
        FlexibleField.int64(self, key)
    }

    func flashBool(_ key: K) -> Bool? {
        FlexibleField.bool(self, key)
    }

    func flashDouble(_ key: K) -> Double? {
        if let value = try? decodeIfPresent(Double.self, forKey: key) {
            return value
        }
        if let text = try? decodeIfPresent(String.self, forKey: key) {
            return Double(text)
        }
        if let value = try? decodeIfPresent(Int64.self, forKey: key) {
            return Double(value)
        }
        return nil
    }

    func flashIntArray(_ key: K) -> [Int]? {
        if let values = try? decodeIfPresent([Int].self, forKey: key) {
            return values
        }
        if let texts = try? decodeIfPresent([String].self, forKey: key) {
            return texts.map { Int($0) ?? 0 }
        }
        return nil
    }
}