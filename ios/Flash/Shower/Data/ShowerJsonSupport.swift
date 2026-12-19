import CoreFoundation
import Foundation

/// 弱类型 JSON 字段读取：兼容数字、布尔与字符串的契约漂移。
enum ShowerJsonSupport {
    static func string(_ value: Any?) -> String? {
        guard let value, !(value is NSNull) else { return nil }
        if let string = value as? String {
            return string
        }
        if let number = value as? NSNumber {
            if CFGetTypeID(number) == CFBooleanGetTypeID() {
                return number.boolValue ? "true" : "false"
            }
            let double = number.doubleValue
            if double.rounded() == double && abs(double) < 9_007_199_254_740_992 {
                return String(Int64(double))
            }
            return String(double)
        }
        return nil
    }

    static func int(_ value: Any?) -> Int? {
        guard let value, !(value is NSNull) else { return nil }
        if let number = value as? NSNumber {
            if CFGetTypeID(number) == CFBooleanGetTypeID() {
                return nil
            }
            let double = number.doubleValue
            guard double.rounded() == double,
                  double >= Double(Int.min),
                  double <= Double(Int.max) else {
                return nil
            }
            return Int(double)
        }
        if let string = value as? String {
            return Int(string)
        }
        return nil
    }

    static func bool(_ value: Any?) -> Bool? {
        guard let value, !(value is NSNull) else { return nil }
        if let number = value as? NSNumber {
            guard CFGetTypeID(number) == CFBooleanGetTypeID() else { return nil }
            return number.boolValue
        }
        if let string = value as? String {
            if string == "true" { return true }
            if string == "false" { return false }
        }
        return nil
    }

    static func object(_ value: Any?) -> [String: Any]? {
        value as? [String: Any]
    }

    static func array(_ value: Any?) -> [Any]? {
        value as? [Any]
    }
}