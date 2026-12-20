import Foundation

/// 饮水订单详情缓存：内存 LRU + 磁盘持久化（跨进程）。
/// 写入先更新内存并累计脏版本，刷新流程收尾时由 `flush` 一次性落盘。
actor PenguinLifeWaterDetailCache {
    private let logger = FlashLogger(name: "PenguinLifeWaterDetailCache")
    private let preferences: FlashPreferences
    private var cache: [String: [String: JSONValue]] = [:]
    /// 访问顺序：末尾为最近使用，头部为最旧。
    private var recency: [String] = []
    private var loaded = false
    private var dirtyVersion = 0
    private var persistedVersion = 0
    private var pendingOrderIds: [String] = []

    init(preferences: FlashPreferences) {
        self.preferences = preferences
    }

    /// 进程启动后首次使用前，从磁盘恢复缓存；文件损坏/读取失败按空缓存继续（不阻塞统计）。
    func ensureLoaded() {
        guard !loaded else { return }
        if let raw = preferences.string(forKey: Self.cacheKey) {
            restore(raw)
        }
        loaded = true
        persistedVersion = dirtyVersion
        OperationTrace.event(
            logger: logger,
            action: "storage-read",
            category: "database",
            outcome: "success",
            message: "water detail cache loaded entries=\(cache.count)"
        )
    }

    func get(_ orderId: String) -> [String: JSONValue]? {
        guard let detail = cache[orderId] else { return nil }
        touch(orderId)
        return detail
    }

    /// 仅更新内存并递增脏版本；落盘由 `flush` 批量完成，落盘失败静默（内存仍有效）。
    func put(_ orderId: String, detail: [String: JSONValue]) {
        cache[orderId] = detail
        touch(orderId)
        evictOverflow()
        dirtyVersion += 1
        pendingOrderIds.append(orderId)
    }

    /// 将当前内存内容一次性写入磁盘；无变更时直接返回。
    func flush() {
        guard dirtyVersion != persistedVersion else { return }
        let version = dirtyVersion
        var persisted: [String: String] = [:]
        for (key, value) in cache {
            if let data = try? JSONEncoder().encode(value), let text = String(data: data, encoding: .utf8) {
                persisted[key] = text
            }
        }
        guard let data = try? JSONEncoder().encode(persisted), let raw = String(data: data, encoding: .utf8) else {
            OperationTrace.subEvent(logger, "storage-write", "failure", "water detail cache store failed")
            return
        }
        preferences.set(raw, forKey: Self.cacheKey)
        persistedVersion = version
        for orderId in pendingOrderIds {
            OperationTrace.subEvent(
                logger,
                "storage-write",
                "success",
                "water detail cache stored orderId=\(orderId)"
            )
        }
        pendingOrderIds.removeAll()
        OperationTrace.subEvent(
            logger,
            "storage-write",
            "success",
            "water detail cache flushed entries=\(cache.count)"
        )
    }

    /// 清空（登出时随会话一并清理），磁盘移除完成后才返回。
    func clear() {
        cache.removeAll()
        recency.removeAll()
        dirtyVersion = 0
        persistedVersion = 0
        pendingOrderIds.removeAll()
        preferences.set(nil, forKey: Self.cacheKey)
        OperationTrace.subEvent(logger, "storage-delete", "success", "water detail cache cleared")
    }

    /// 解析磁盘快照并仅填充内存（数据本就在磁盘，无需写回）；整体损坏与单条损坏均忽略。
    private func restore(_ raw: String) {
        guard let data = raw.data(using: .utf8),
              let persisted = try? JSONDecoder().decode([String: String].self, from: data) else {
            OperationTrace.subEvent(logger, "storage-corrupt", "failure", "water detail cache restore failed")
            return
        }
        for (orderId, json) in persisted {
            guard let detailData = json.data(using: .utf8),
                  let value = try? JSONDecoder().decode(JSONValue.self, from: detailData),
                  case .object(let detail) = value else {
                OperationTrace.subEvent(
                    logger,
                    "storage-corrupt",
                    "failure",
                    "water detail cache entry corrupt orderId=\(orderId)"
                )
                continue
            }
            cache[orderId] = detail
            recency.append(orderId)
        }
        evictOverflow()
    }

    private func touch(_ orderId: String) {
        if let index = recency.firstIndex(of: orderId) {
            recency.remove(at: index)
        }
        recency.append(orderId)
    }

    private func evictOverflow() {
        while recency.count > Self.capacity {
            let eldest = recency.removeFirst()
            cache.removeValue(forKey: eldest)
        }
    }

    private static let cacheKey = "water_detail_cache"
    private static let capacity = 64
}