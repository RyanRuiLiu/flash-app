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

    /// 订单导航 id：`id` → `orderId` → `orderNo` 第一个非空（去首尾空白）。
    func navigationId() -> String? {
        for key in ["id", "orderId", "orderNo"] {
            if let value = field(key)?.trimmedNonBlank {
                return value
            }
        }
        return nil
    }

    /// 列表项自带的完成时间：顶层 `completeTime`/`compleTime` 或订单项 `compleTime` 第一个非空；洗衣机项优先。
    func completeTimeRaw() -> String? {
        for key in ["completeTime", "compleTime"] {
            if let value = field(key)?.trimmedNonBlank {
                return value
            }
        }
        for item in orderedTradeOrderItems() {
            if let value = (item["compleTime"] ?? nil)?.trimmedNonBlank {
                return value
            }
        }
        return nil
    }

    /// 订单项内全部 goodsId 候选；`goodsCategory=00` 的洗衣机项优先于附加商品项。
    func goodsPicks() -> [String] {
        orderedTradeOrderItems().compactMap { item in
            (item["goodsId"] ?? nil)?.trimmedNonBlank
        }
    }

    /// 洗衣机分类项排在附加商品项之前，保持同分类内原顺序。
    private func orderedTradeOrderItems() -> [[String: String?]] {
        let washer = tradeOrderItems.filter { item in
            (item["goodsCategory"] ?? nil)?.trimmedNonBlank
                == PenguinLifeApiConfig.categoryCodeWasher
        }
        let other = tradeOrderItems.filter { item in
            (item["goodsCategory"] ?? nil)?.trimmedNonBlank
                != PenguinLifeApiConfig.categoryCodeWasher
        }
        return washer + other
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
                fields[key] = NSDecimalNumber(decimal: number).stringValue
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
                        itemFields[key] = NSDecimalNumber(decimal: number).stringValue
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
    /// 从订单列表项映射正在使用的洗衣机订单；状态不是使用中或缺少商品/订单标识时返回 nil。
    /// 商品选择顺序：洗衣机分类项优先，其次已登记设备商品，再回退首个订单项商品。
    func toWasherRunningOrder(
        preferredGoodsIds: Set<String> = []
    ) -> PenguinLifeWasherRunningOrder? {
        let picks = goodsPicks()
        guard intValue("orderStatus") == PenguinLifeWasherOrderStatus.running,
              let goodsId = picks.first(where: { preferredGoodsIds.contains($0) }) ?? picks.first,
              let orderId = navigationId()
        else {
            return nil
        }
        return PenguinLifeWasherRunningOrder(
            goodsId: goodsId,
            orderNo: field("orderNo")?.trimmedNonBlank ?? orderId,
            orderId: orderId,
            completeTimeEpochMs: penguinLifeWasherParseCompleteTime(completeTimeRaw()),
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
    /// 用 `order/detail` 的真实完成时间（机器回报，可能长于标记时长）补齐倒计时；失败保持列表自带值。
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