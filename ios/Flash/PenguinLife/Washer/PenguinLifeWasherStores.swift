import Foundation

/// 建单成功的洗衣机运行订单：星火单带池会话 token，非星火单为 nil（使用本人会话）。
struct PenguinLifeWasherRunningOrderEntry: Codable, Equatable {
    let orderId: String
    let goodsId: String
    let payToken: String?
    let createdAt: Int64
}

/// 洗衣机运行订单登记表：本地存储 SSOT，整列密文落盘。
///
/// 星火与非星火建单成功均登记，主页卡按订单号直查详情取剩余时间，避免依赖 order/list
/// 的状态与商品匹配；密文损坏按空表处理（下次写盘自愈），订单终态或会话失效时由卡片刷新剔除。
final class PenguinLifeWasherRunningOrderStore {
    private let logger = FlashLogger(name: "PenguinLifeWasherRunningOrderStore")
    private let preferences: FlashPreferences
    private let secretCipher: FlashSecretCipher

    init(preferences: FlashPreferences, secretCipher: FlashSecretCipher) {
        self.preferences = preferences
        self.secretCipher = secretCipher
    }

    /// 当前登记项（创建时间升序）。
    var entries: [PenguinLifeWasherRunningOrderEntry] {
        decode()
    }

    /// 登记一笔建单成功的运行订单；同订单号原位更新。落盘失败静默（内存链路不受影响）。
    func register(_ entry: PenguinLifeWasherRunningOrderEntry) {
        let decoded = decodeState()
        guard decoded.writable else { return }
        do {
            var current = decoded.entries
            if let index = current.firstIndex(where: { $0.orderId == entry.orderId }) {
                current[index] = entry
            } else {
                current.append(entry)
            }
            preferences.set(try encode(current), forKey: Self.key)
            OperationTrace.subEvent(
                logger,
                "storage-write",
                "success",
                "running order registered orderId=\(entry.orderId)"
            )
        } catch {
            OperationTrace.subEvent(
                logger,
                "storage-write",
                "failure",
                "running order register failed: \(error.localizedDescription)"
            )
        }
    }

    /// 移除登记（已完成/已失效/会话失效）；落盘失败静默，下次刷新重剔。
    func remove(orderId: String) {
        let decoded = decodeState()
        guard decoded.writable else { return }
        do {
            let remaining = decoded.entries.filter { $0.orderId != orderId }
            preferences.set(try encode(remaining), forKey: Self.key)
            OperationTrace.subEvent(
                logger,
                "storage-delete",
                "success",
                "running order removed orderId=\(orderId)"
            )
        } catch {
            OperationTrace.subEvent(
                logger,
                "storage-delete",
                "failure",
                "running order remove failed: \(error.localizedDescription)"
            )
        }
    }

    private func decode() -> [PenguinLifeWasherRunningOrderEntry] {
        decodeState().entries
    }

    private func decodeState() -> (entries: [PenguinLifeWasherRunningOrderEntry], writable: Bool) {
        guard let raw = preferences.string(forKey: Self.key), !raw.isEmpty else {
            return ([], true)
        }
        do {
            let plaintext = try secretCipher.decrypt(raw)
            let entries = try JSONDecoder().decode([PenguinLifeWasherRunningOrderEntry].self, from: Data(plaintext.utf8))
            return (entries, true)
        } catch let error as FlashCipherError where error.isKeychainFailure {
            OperationTrace.subEvent(
                logger,
                "storage-read",
                "failure",
                "running order keychain unavailable, preserving stored list"
            )
            return ([], false)
        } catch {
            OperationTrace.subEvent(
                logger,
                "storage-corrupt",
                "failure",
                "running order cipher corrupt, using empty list: \(error.localizedDescription)"
            )
            return ([], true)
        }
    }

    private func encode(_ entries: [PenguinLifeWasherRunningOrderEntry]) throws -> String {
        let data = try JSONEncoder().encode(entries)
        let json = String(data: data, encoding: .utf8) ?? "[]"
        return try secretCipher.encrypt(json)
    }

    private static let key = "washer_interception_orders"
}

/// 扫码添加的洗衣机登记：支付成功后常驻主页卡（重启保留），订单终结即剔除。
///
/// 随登记保存 `orderId` 与截取模式的池会话 `payToken`，供卡片刷新按订单判终结；
/// 整列密文落盘（payToken 为会话凭证），损坏按空表处理。
struct PenguinLifeWasherScannedEntry: Codable, Equatable {
    let goodsId: String
    let name: String
    let orderId: String
    let payToken: String?
    let createdAt: Int64
}

/// 扫码洗衣机登记表：本地存储 SSOT，整列密文落盘。
final class PenguinLifeWasherScannedStore {
    private let logger = FlashLogger(name: "PenguinLifeWasherScannedStore")
    private let preferences: FlashPreferences
    private let secretCipher: FlashSecretCipher

    init(preferences: FlashPreferences, secretCipher: FlashSecretCipher) {
        self.preferences = preferences
        self.secretCipher = secretCipher
    }

    /// 当前登记（首次添加顺序；同机重洗原位更新，格子位置不变）。
    var entries: [PenguinLifeWasherScannedEntry] {
        decode()
    }

    /// 登记一台扫码洗衣机（同 goodsId 原位更新名称与订单引用）；落盘失败静默。
    func register(_ entry: PenguinLifeWasherScannedEntry) {
        let decoded = decodeState()
        guard decoded.writable else { return }
        do {
            var current = decoded.entries
            if let index = current.firstIndex(where: { $0.goodsId == entry.goodsId }) {
                current[index] = entry
            } else {
                current.append(entry)
            }
            preferences.set(try encode(current), forKey: Self.key)
            OperationTrace.subEvent(
                logger,
                "storage-write",
                "success",
                "scanned washer registered goodsId=\(entry.goodsId)"
            )
        } catch {
            OperationTrace.subEvent(
                logger,
                "storage-write",
                "failure",
                "scanned washer register failed: \(error.localizedDescription)"
            )
        }
    }

    /// 移除登记（订单完成 / 失效 / 服务端判非）；落盘失败静默，下次刷新重剔。
    func remove(goodsId: String) {
        let decoded = decodeState()
        guard decoded.writable else { return }
        do {
            let remaining = decoded.entries.filter { $0.goodsId != goodsId }
            preferences.set(try encode(remaining), forKey: Self.key)
            OperationTrace.subEvent(
                logger,
                "storage-delete",
                "success",
                "scanned washer removed goodsId=\(goodsId)"
            )
        } catch {
            OperationTrace.subEvent(
                logger,
                "storage-delete",
                "failure",
                "scanned washer remove failed: \(error.localizedDescription)"
            )
        }
    }

    private func decode() -> [PenguinLifeWasherScannedEntry] {
        decodeState().entries
    }

    private func decodeState() -> (entries: [PenguinLifeWasherScannedEntry], writable: Bool) {
        guard let raw = preferences.string(forKey: Self.key), !raw.isEmpty else {
            return ([], true)
        }
        do {
            let plaintext = try secretCipher.decrypt(raw)
            let entries = try JSONDecoder().decode([PenguinLifeWasherScannedEntry].self, from: Data(plaintext.utf8))
            return (entries, true)
        } catch let error as FlashCipherError where error.isKeychainFailure {
            OperationTrace.subEvent(
                logger,
                "storage-read",
                "failure",
                "scanned washer keychain unavailable, preserving stored list"
            )
            return ([], false)
        } catch {
            OperationTrace.subEvent(
                logger,
                "storage-corrupt",
                "failure",
                "scanned washer cipher corrupt, using empty list: \(error.localizedDescription)"
            )
            return ([], true)
        }
    }

    private func encode(_ entries: [PenguinLifeWasherScannedEntry]) throws -> String {
        let data = try JSONEncoder().encode(entries)
        let json = String(data: data, encoding: .utf8) ?? "[]"
        return try secretCipher.encrypt(json)
    }

    private static let key = "washer_scanned_devices"
}

/// 「上次选中的洗衣类型」偏好（按名称匹配，全局跨洗衣机）。
protocol PenguinLifeWasherLastSkuStore {
    /// 上次选中的洗衣类型名称；从未选择或无记录时为 nil。
    var lastSkuName: String? { get }

    /// 记录本次选中的洗衣类型名称。
    func store(skuName: String)
}

/// 本地偏好实现。
final class PenguinLifeWasherLastSkuStoreImpl: PenguinLifeWasherLastSkuStore {
    private let logger = FlashLogger(name: "PenguinLifeWasherLastSkuStore")
    private let preferences: FlashPreferences

    init(preferences: FlashPreferences) {
        self.preferences = preferences
    }

    var lastSkuName: String? {
        guard let raw = preferences.string(forKey: Self.key), !raw.isEmpty else {
            return nil
        }
        return raw
    }

    /// 落盘失败静默（偏好仅辅助预选）。
    func store(skuName: String) {
        preferences.set(skuName, forKey: Self.key)
        OperationTrace.subEvent(logger, "storage-write", "success", "last washer sku stored")
    }

    private static let key = "washer_last_sku_name"
}