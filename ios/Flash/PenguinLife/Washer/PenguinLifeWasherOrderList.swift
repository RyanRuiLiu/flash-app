import Foundation

/// `order/list` 单项的弱 schema 解析视图（洗衣机待支付/运行订单共用）。
///
/// null 与空串区分，嵌套 `tradeOrderItem` 白名单抽取。
struct PenguinLifeWasherOrderListItem: Equatable {
    let fields: [String: String?]
    let tradeOrderItems: [[String: String?]]

    func field(_ key: String) -> String? {
        guard let value = fields[key] else { return nil }
        return value
    }

    func intValue(_ key: String) -> Int? {
        guard let raw = field(key) else { return nil }
        return Int(raw)
    }

    /// 订单导航 id：`id` → `orderId` → `orderNo` 第一个非空。
    func navigationId() -> String? {
        for key in ["id", "orderId", "orderNo"] {
            if let value = field(key), !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return value
            }
        }
        return nil
    }

    /// 订单项内全部 goodsId 候选。
    func goodsPicks() -> [String] {
        tradeOrderItems.compactMap { item in
            guard let raw = item["goodsId"] ?? nil else { return nil }
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
    }
}

/// 服务端 `order/list` 中当前用户正在使用的洗衣机订单摘要。
struct PenguinLifeWasherRunningOrder: Equatable {
    let goodsId: String
    let orderNo: String
    let orderId: String?
    let completeTimeEpochMs: Int64?
    /// 故障展示原文（`trade/device/find_fault` 的 faultDesc，如「门锁异常」）；无故障为 nil。
    let faultText: String?
    let machineFunctionName: String?
    let markMinutes: Int?
    let payPrice: String?
}

/// `order/list` 响应 data 载荷 → 列表项视图；仅认 `list` 对象数组。
func parseWasherOrderListItems(_ data: JSONValue?) -> [PenguinLifeWasherOrderListItem] {
    guard case .object(let object)? = data,
          case .array(let list)? = object["list"]
    else {
        return []
    }
    return list.compactMap { element -> PenguinLifeWasherOrderListItem? in
        guard case .object(let entry) = element else { return nil }
        return entry.toWasherOrderListItem()
    }
}

private extension Dictionary where Key == String, Value == JSONValue {
    func toWasherOrderListItem() -> PenguinLifeWasherOrderListItem {
        var fields: [String: String?] = [:]
        for (key, value) in self {
            switch value {
            case .string(let text):
                fields[key] = text
            case .number(let number):
                fields[key] = number == number.rounded() && abs(number) < 1e15
                    ? String(Int64(number)) : String(number)
            case .bool(let flag):
                fields[key] = flag ? "true" : "false"
            case .null, .object, .array:
                fields[key] = nil
            }
        }
        var items: [[String: String?]] = []
        if case .array(let rawItems)? = self["tradeOrderItem"] {
            for raw in rawItems {
                guard case .object(let entry) = raw else { continue }
                var itemFields: [String: String?] = [:]
                for (key, value) in entry {
                    switch value {
                    case .string(let text):
                        itemFields[key] = text
                    case .number(let number):
                        itemFields[key] = number == number.rounded() && abs(number) < 1e15
                            ? String(Int64(number)) : String(number)
                    case .bool(let flag):
                        itemFields[key] = flag ? "true" : "false"
                    case .null, .object, .array:
                        itemFields[key] = nil
                    }
                }
                items.append(itemFields)
            }
        }
        return PenguinLifeWasherOrderListItem(fields: fields, tradeOrderItems: items)
    }
}

extension PenguinLifeWasherOrderListItem {
    /// 从订单列表项映射正在使用的洗衣机订单；状态不是使用中或 goodsId 不匹配时返回 nil。
    func toWasherRunningOrder(goodsIds: Set<String>) -> PenguinLifeWasherRunningOrder? {
        let goodsId = goodsPicks().first { goodsIds.contains($0) }
        let orderId = navigationId()
        guard intValue("orderStatus") == PenguinLifeWasherOrderStatus.running,
              let goodsId,
              let orderId, !orderId.isEmpty
        else {
            return nil
        }
        return PenguinLifeWasherRunningOrder(
            goodsId: goodsId,
            orderNo: field("orderNo") ?? orderId,
            orderId: orderId,
            completeTimeEpochMs: nil,
            faultText: nil,
            machineFunctionName: field("machineFunctionName"),
            markMinutes: intValue("markMinutes"),
            payPrice: field("payPrice")
        )
    }
}

extension PenguinLifeWasherOrderSnapshot {
    /// 从订单详情快照映射正在使用的洗衣机订单（登记订单路径）；状态不是使用中时返回 nil。
    func toWasherRunningOrder(goodsId: String) -> PenguinLifeWasherRunningOrder? {
        guard orderStatus == PenguinLifeWasherOrderStatus.running else { return nil }
        return PenguinLifeWasherRunningOrder(
            goodsId: goodsId,
            orderNo: orderNo,
            orderId: orderId,
            completeTimeEpochMs: penguinLifeWasherParseCompleteTime(completeTime),
            faultText: nil,
            machineFunctionName: machineFunctionName,
            markMinutes: markMinutes,
            payPrice: payPrice
        )
    }
}

extension PenguinLifeWasherRunningOrder {
    /// 用 `order/detail` 的真实完成时间（机器回报，可能长于标记时长）补齐倒计时；失败保持 nil。
    func withServerCompleteTime(
        fetchDetail: (String) async -> PenguinLifeWasherOrderSnapshot?
    ) async -> PenguinLifeWasherRunningOrder {
        guard let orderId else { return self }
        guard let detail = await fetchDetail(orderId) else { return self }
        guard let completeTime = penguinLifeWasherParseCompleteTime(detail.completeTime) else {
            return self
        }
        var copy = self
        copy = PenguinLifeWasherRunningOrder(
            goodsId: copy.goodsId,
            orderNo: copy.orderNo,
            orderId: copy.orderId,
            completeTimeEpochMs: completeTime,
            faultText: copy.faultText,
            machineFunctionName: copy.machineFunctionName,
            markMinutes: copy.markMinutes,
            payPrice: copy.payPrice
        )
        return copy
    }

    /// 用 `trade/device/find_fault`（按订单实时判定）补齐故障展示原文；官方语义为 `ifFault` 判定。
    func withFaultText(fetchFault: (String) async -> String?) async -> PenguinLifeWasherRunningOrder {
        let text = await fetchFault(orderNo)
        return PenguinLifeWasherRunningOrder(
            goodsId: goodsId,
            orderNo: orderNo,
            orderId: orderId,
            completeTimeEpochMs: completeTimeEpochMs,
            faultText: text,
            machineFunctionName: machineFunctionName,
            markMinutes: markMinutes,
            payPrice: payPrice
        )
    }
}