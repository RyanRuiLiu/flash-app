import Foundation

/// 扫码识别到的设备标识类型（对应 query 键，亦为 scan/v2 请求键）。
enum PenguinLifeScanIdType: String, CaseIterable {
    case nqt = "NQT"
    case imei = "IMEI"
    case sn = "SN"

    var queryKey: String { rawValue }
}

/// 解析成功的二维码载荷。
struct PenguinLifeScanQrPayload: Equatable {
    let idType: PenguinLifeScanIdType
    let value: String
}

/// 胖乖设备二维码 payload 解析。
///
/// - 主域名须为 `qiekj.com`（任意子域）；不校验 path。
/// - 参数优先级：NQT → IMEI → SN。
enum PenguinLifeScanQrParser {
    private static let rootHost = "qiekj.com"

    /// 解析扫码原始串；域名不符或无 NQT/IMEI/SN 时返回 nil。
    static func parse(rawValue: String) -> PenguinLifeScanQrPayload? {
        let trimmed = rawValue.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let components = URLComponents(string: trimmed), isQiekjHost(components.host) else {
            return nil
        }
        let queryItems = components.queryItems ?? []
        for idType in PenguinLifeScanIdType.allCases {
            let candidate =
                queryItems
                .first { $0.name == idType.queryKey && !($0.value ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            if let candidate {
                let value = (candidate.value ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if !value.isEmpty {
                    return PenguinLifeScanQrPayload(idType: idType, value: value)
                }
            }
        }
        return nil
    }

    private static func isQiekjHost(_ host: String?) -> Bool {
        guard let host, !host.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return false
        }
        let normalized = host.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return normalized == rootHost || normalized.hasSuffix(".\(rootHost)")
    }
}