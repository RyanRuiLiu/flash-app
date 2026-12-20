import Foundation

/// 饮水订单分页拉取常量。
enum PenguinLifeWaterPaging {
    static let pageSize = 30
    static let maxPages = 10
    static let detailRetry = 1
}

/// 分页不完整错误：整次刷新失败，不写部分统计。
struct PenguinLifeWaterPaginationIncompleteError: Error, LocalizedError {
    var errorDescription: String? { "饮水订单过多，无法完成摘要统计" }
}

/// 最近一次成功刷新的订单明细与统计窗口；筛选切换时本地重算，不重新请求。
struct PenguinLifeWaterOrdersSnapshot: Equatable {
    let orders: [PenguinLifeWaterIncludedOrder]
    let boundaries: PenguinLifeWaterDayBoundaries
}

/// 饮水订单仓库契约：order/list 分页 → order/detail（LRU 缓存）→ 订单明细快照。
protocol PenguinLifeWaterRepository: AnyObject {
    /// 订单明细快照（筛选与聚合的数据源）。
    var ordersSnapshot: PenguinLifeWaterOrdersSnapshot? { get }

    /// 刷新近 7 天饮水订单明细；分页未完成或任一详情最终失败时整次失败，不写部分统计。
    func refreshWaterOrders() async throws -> PenguinLifeWaterOrdersSnapshot

    /// 仅当会话仍有效时提交快照；会话已变更时放弃本次刷新结果。
    func refreshWaterOrders(isCurrent: @escaping () -> Bool) async throws -> PenguinLifeWaterOrdersSnapshot

    /// 清空详情缓存与订单快照（登出时随会话一并清理）。
    func clearCaches() async

    /// 重置订单快照（刷新失败时清旧数据，卡片以「—」呈现）。
    func resetOrdersSnapshot()
}

extension PenguinLifeWaterRepository {
    /// 仅当会话仍有效时提交快照；会话已变更时放弃本次刷新结果。
    func refreshWaterOrders(isCurrent: @escaping () -> Bool) async throws -> PenguinLifeWaterOrdersSnapshot {
        guard isCurrent() else { throw CancellationError() }
        let snapshot = try await refreshWaterOrders()
        guard isCurrent() else { throw CancellationError() }
        return snapshot
    }
}

/// 饮水订单仓库实现。
final class PenguinLifeWaterRepositoryImpl: PenguinLifeWaterRepository {
    private let logger = FlashLogger(name: "PenguinLifeWaterRepository")
    private let remote: PenguinLifeRemoteDataSource
    private let detailCache: PenguinLifeWaterDetailCache
    private let now: () -> Date
    private let timeZone: TimeZone
    private let snapshotLock = NSLock()
    private var storedOrdersSnapshot: PenguinLifeWaterOrdersSnapshot?

    var ordersSnapshot: PenguinLifeWaterOrdersSnapshot? {
        snapshotLock.lock()
        defer { snapshotLock.unlock() }
        return storedOrdersSnapshot
    }

    init(
        remote: PenguinLifeRemoteDataSource,
        detailCache: PenguinLifeWaterDetailCache,
        now: @escaping () -> Date = Date.init,
        timeZone: TimeZone = .current
    ) {
        self.remote = remote
        self.detailCache = detailCache
        self.now = now
        self.timeZone = timeZone
    }

    func clearCaches() async {
        await detailCache.clear()
        replaceOrdersSnapshot(nil)
    }

    func resetOrdersSnapshot() {
        replaceOrdersSnapshot(nil)
    }

    func refreshWaterOrders() async throws -> PenguinLifeWaterOrdersSnapshot {
        try await refreshWaterOrders(isCurrent: { true })
    }

    func refreshWaterOrders(isCurrent: @escaping () -> Bool) async throws -> PenguinLifeWaterOrdersSnapshot {
        async let cacheLoaded: Void = detailCache.ensureLoaded()
        let boundaries = PenguinLifeWaterDayBoundaries(now: now(), timeZone: timeZone)
        let listItems = try await paginateWaterOrders(boundaries: boundaries)
        await cacheLoaded
        let candidates = filterCandidates(listItems, boundaries: boundaries)
        let included = try await fetchIncludedOrders(candidates)
        let snapshot = PenguinLifeWaterOrdersSnapshot(orders: included, boundaries: boundaries)
        guard isCurrent() else { throw CancellationError() }
        replaceOrdersSnapshot(snapshot)
        await detailCache.flush()
        return snapshot
    }

    private func replaceOrdersSnapshot(_ snapshot: PenguinLifeWaterOrdersSnapshot?) {
        snapshotLock.lock()
        storedOrdersSnapshot = snapshot
        snapshotLock.unlock()
    }

    /// 分页拉取饮水订单，直到覆盖近 7 天窗口或短页；超过上限整次失败。
    private func paginateWaterOrders(
        boundaries: PenguinLifeWaterDayBoundaries
    ) async throws -> [[String: JSONValue]] {
        var items: [[String: JSONValue]] = []
        var seenIds = Set<String>()
        var page = 1
        while page <= PenguinLifeWaterPaging.maxPages {
            let envelope = try await fetchOrderListPage(page: page)
            try envelope.requireSuccess()
            let pageItems = extractPageItems(envelope)
            var fresh: [[String: JSONValue]] = []
            for item in pageItems {
                guard let id = itemNavigationId(item), seenIds.insert(id).inserted else { continue }
                fresh.append(item)
            }
            items.append(contentsOf: fresh)
            if pageItems.count < PenguinLifeWaterPaging.pageSize {
                return items
            }
            let earliest = fresh
                .compactMap { parseWaterCreateTime(itemFieldValue($0, keyCreateTime), timeZone: timeZone) }
                .min()
            if let earliest, earliest < boundaries.last7DaysStart {
                return items
            }
            page += 1
        }
        throw PenguinLifeWaterPaginationIncompleteError()
    }

    private func fetchOrderListPage(page: Int) async throws -> PenguinLifeApiEnvelope {
        try await remote.orderList(fields: [
            PenguinLifeApiConfig.fieldPage: String(page),
            PenguinLifeApiConfig.fieldPageSize: String(PenguinLifeWaterPaging.pageSize),
            PenguinLifeApiConfig.fieldOrderStatus: PenguinLifeApiConfig.orderStatusAll,
            PenguinLifeApiConfig.fieldDisplayTag: PenguinLifeApiConfig.displayTagWater,
        ]).get()
    }

    /// 过滤出 createTime 落在近 7 天窗口的列表项。
    private func filterCandidates(
        _ items: [[String: JSONValue]],
        boundaries: PenguinLifeWaterDayBoundaries
    ) -> [[String: JSONValue]] {
        items.filter { item in
            guard let time = parseWaterCreateTime(itemFieldValue(item, keyCreateTime), timeZone: timeZone) else {
                return false
            }
            return time >= boundaries.last7DaysStart && time < boundaries.tomorrowStart
        }
    }

    /// 拉取详情并解析订单；无效订单（无 id/时间/饮水量）剔除，详情最终失败则整次失败。
    private func fetchIncludedOrders(
        _ candidates: [[String: JSONValue]]
    ) async throws -> [PenguinLifeWaterIncludedOrder] {
        try await withThrowingTaskGroup(of: (Int, PenguinLifeWaterIncludedOrder?).self) { group in
            for (index, item) in candidates.enumerated() {
                group.addTask {
                    (index, try await self.fetchIncludedOrder(item))
                }
            }
            var pairs: [(Int, PenguinLifeWaterIncludedOrder?)] = []
            for try await pair in group {
                pairs.append(pair)
            }
            return pairs.sorted { $0.0 < $1.0 }.compactMap { $0.1 }
        }
    }

    private func fetchIncludedOrder(_ item: [String: JSONValue]) async throws -> PenguinLifeWaterIncludedOrder? {
        let orderId = itemNavigationId(item)
        let createTime = parseWaterCreateTime(itemFieldValue(item, keyCreateTime), timeZone: timeZone)
        let detail: [String: JSONValue]?
        if let orderId, createTime != nil {
            detail = try await fetchDetailWithRetry(orderId: orderId)
        } else {
            detail = nil
        }
        let volumeMl = detail.flatMap { waterOriginalValueMl($0) }
        guard let detail, let createTime, let volumeMl else { return nil }
        return PenguinLifeWaterIncludedOrder(
            createTime: createTime,
            volumeMl: volumeMl,
            amountYuan: waterDetailAmountYuan(detail),
            machineName: itemFieldValue(item, keyMachineName),
            goodsId: itemGoodsId(item)
        )
    }

    /// 订单所属设备 goodsId（`tradeOrderItem[].goodsId`，水单取第一个）；缺失为 nil。
    private func itemGoodsId(_ item: [String: JSONValue]) -> String? {
        guard case .array(let entries)? = item[keyTradeOrderItem] else { return nil }
        for entry in entries {
            guard case .object(let object) = entry,
                  let goodsId = object[keyGoodsId]?.primitiveContent,
                  goodsId.trimmedNonBlank != nil else { continue }
            return goodsId
        }
        return nil
    }

    /// 详情拉取：LRU 缓存 + 失败重试一次；重试后仍失败则抛出最后一次错误。
    private func fetchDetailWithRetry(orderId: String) async throws -> [String: JSONValue] {
        if let cached = await detailCache.get(orderId) {
            return cached
        }
        var lastError: Error = PenguinLifeError.network("order/detail 无响应")
        for _ in 0..<(PenguinLifeWaterPaging.detailRetry + 1) {
            do {
                let envelope = try await remote.orderDetail(fields: [
                    PenguinLifeApiConfig.fieldOrderId: orderId,
                ]).get()
                try envelope.requireSuccess()
                guard let data = envelope.data, case .object(let detail) = data else {
                    throw PenguinLifeError.business(code: envelope.code, message: envelope.msg ?? "")
                }
                await detailCache.put(orderId, detail: detail)
                return detail
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                lastError = error
            }
        }
        throw lastError
    }

    private func extractPageItems(_ envelope: PenguinLifeApiEnvelope) -> [[String: JSONValue]] {
        guard case .object(let data)? = envelope.data,
              case .array(let items)? = data["items"] else {
            return []
        }
        return items.compactMap { item in
            if case .object(let object) = item { return object }
            return nil
        }
    }

    private func itemNavigationId(_ item: [String: JSONValue]) -> String? {
        for key in [keyId, keyOrderId, keyOrderNo] {
            if let content = item[key]?.primitiveContent, content.trimmedNonBlank != nil {
                return content
            }
        }
        return nil
    }

    private func itemFieldValue(_ item: [String: JSONValue], _ key: String) -> String? {
        item[key]?.primitiveContent
    }
}

private let keyId = "id"
private let keyOrderId = "orderId"
private let keyOrderNo = "orderNo"
private let keyCreateTime = "createTime"
private let keyMachineName = "machineName"
private let keyTradeOrderItem = "tradeOrderItem"
private let keyGoodsId = "goodsId"
private let keyPayPrice = "payPrice"
private let keyTokenCoinDiscount = "tokenCoinDiscount"

/// 饮水量：`waterUse.originalValue`（ml），缺失或 ≤0 视为无效订单。
func waterOriginalValueMl(_ detail: [String: JSONValue]) -> Int64? {
    guard case .object(let waterUse)? = detail["waterUse"],
          let raw = waterUse["originalValue"]?.primitiveContent,
          let value = Int64(raw),
          value > 0 else {
        return nil
    }
    return value
}

/// 金额（元）= payPrice + tokenCoinDiscount；缺失按 0。
func waterDetailAmountYuan(_ detail: [String: JSONValue]) -> Decimal {
    decimalFieldValue(detail, keyPayPrice) + decimalFieldValue(detail, keyTokenCoinDiscount)
}

private func decimalFieldValue(_ detail: [String: JSONValue], _ key: String) -> Decimal {
    guard let content = detail[key]?.primitiveContent else { return .zero }
    let stripped = content.hasPrefix("¥") ? String(content.dropFirst()) : content
    return Decimal(string: stripped, locale: Locale(identifier: "en_US_POSIX")) ?? .zero
}