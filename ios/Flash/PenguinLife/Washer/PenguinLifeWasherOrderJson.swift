import Foundation

/// 洗衣机 `trade/preview/v4` 与 `trade/create` 的 `items` JSON。
func buildWasherItemsJson(session: PenguinLifeWasherSession) -> String {
    guard let sku = session.selectedSku else { return "[]" }
    var items: [[String: String]] = [
        [
            "amount": "1",
            "goodsId": session.device.goodsId,
            "num": "1",
            "price": "",
            "skuId": sku.skuId,
            "soldType": "1",
        ],
    ]
    for item in session.selectedAttachItems {
        items.append([
            "amount": String(max(item.copies, 1)),
            "goodsId": item.goodsId,
            "num": "1",
            "price": "",
            "skuId": item.skuId,
            "soldType": "1",
        ])
    }
    return encodeJSONString(items) ?? "[]"
}

/// `forbiddenPromotions`；`orgId` 缺失时返回空数组。
func buildWasherForbiddenPromotions(orgId: String?) -> String {
    var promotions: [[String: String]] = []
    if let entry = washerForbiddenEntry(orgId: orgId) {
        promotions.append(entry)
    }
    return encodeJSONString(promotions) ?? "[]"
}

/// 截取模式重算用 `promotions`：preview 响应的优惠项按选择规则映射为请求条目；
/// `promotionsJson` 缺失或不可解析时返回空数组。
func buildWasherReselectedPromotionsJson(promotionsJson: String?) -> String {
    let entries =
        parseWasherPromotionOptions(promotionsJson)
        .filter { $0.isSelectedForOrder() }
        .map { $0.toRequestEntry() }
    return encodeJSONString(entries) ?? "[]"
}

/// 截取模式下单用 `promotions`：同选择规则（券 + 积分实付最优净价）
/// + type-4 排除条目（现金支付不耗小票）；`promotionsJson` 缺失时回落排除表形态。
func buildWasherCreatePromotionsJson(promotionsJson: String?, orgId: String?) -> String {
    var entries =
        parseWasherPromotionOptions(promotionsJson)
        .filter { $0.isSelectedForOrder() }
        .map { $0.toRequestEntry() }
    if let forbidden = washerForbiddenEntry(orgId: orgId) {
        entries.append(forbidden)
    }
    return encodeJSONString(entries) ?? "[]"
}

/// auto preview 的预估净价：券后价减去可用 type-8 积分抵扣。
/// 仅用于决定是否对该候选跑 manual 确认；最终价格仍以 manual preview 为准。
func washerProvisionalNetPrice(preview: PenguinLifeWasherPreview) -> Decimal? {
    guard let realPrice = preview.realPrice, let price = Decimal(string: realPrice) else {
        return nil
    }
    let points = parseWasherPromotionOptions(preview.promotionsJson)
        .first { $0.promotionType == promoPointsType && $0.isAvailable }
    let deduct = points?.promotionDetail?.discountPrice.map { Decimal($0) } ?? .zero
    return max(price - deduct, .zero)
}

private func parseWasherPromotionOptions(_ promotionsJson: String?) -> [WasherPromotionOption] {
    guard let promotionsJson, !promotionsJson.isEmpty else { return [] }
    do {
        let groups = try PenguinLifeJson.decode([WasherPromotionGroup].self, from: Data(promotionsJson.utf8))
        return groups.flatMap { $0.options }
    } catch {
        OperationTrace.failure(
            FlashLogger(name: "PenguinLifeWasherOrderJson"),
            error,
            "促销选项解析失败，按空选项处理"
        )
        return []
    }
}

private func washerForbiddenEntry(orgId: String?) -> [String: String]? {
    guard let orgId, !orgId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
        return nil
    }
    return [
        "assetId": "0",
        "oldPromotionId": oldPromotionId,
        "orgId": orgId,
        "promotionId": "0",
        "promotionType": promotionTypeForbidden,
    ]
}

private func encodeJSONString(_ value: [[String: String]]) -> String? {
    guard
        let data = try? JSONSerialization.data(withJSONObject: value, options: [.sortedKeys]),
        let text = String(data: data, encoding: .utf8)
    else {
        return nil
    }
    return text
}

private struct WasherPromotionGroup: Decodable {
    let options: [WasherPromotionOption]

    private enum CodingKeys: String, CodingKey {
        case options
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        options = (try? container.decodeIfPresent([WasherPromotionOption].self, forKey: .options)) ?? []
    }
}

/// preview 响应的单个优惠选项；数字字段服务端均以 JSON 数值下发。
private struct WasherPromotionOption: Decodable {
    let promotionId: Int64
    let promotionType: Int
    let assetId: Int64
    let oldPromotionId: String
    let orgId: Int64
    let isAvailable: Bool
    let isUsed: Bool
    let promotionDetail: WasherPromotionDetail?

    private enum CodingKeys: String, CodingKey {
        case promotionId, promotionType, assetId, oldPromotionId, orgId, isAvailable, isUsed, promotionDetail
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        promotionId = container.flashInt64(.promotionId) ?? 0
        promotionType = container.flashInt(.promotionType) ?? 0
        assetId = container.flashInt64(.assetId) ?? 0
        oldPromotionId = container.flashString(.oldPromotionId) ?? ""
        orgId = container.flashInt64(.orgId) ?? 0
        isAvailable = container.flashBool(.isAvailable) ?? false
        isUsed = container.flashBool(.isUsed) ?? false
        promotionDetail = try? container.decodeIfPresent(WasherPromotionDetail.self, forKey: .promotionDetail)
    }

    /// 优惠项选择规则：已选中项 + 可用积分项（type 8）。
    func isSelectedForOrder() -> Bool {
        isUsed || (promotionType == promoPointsType && isAvailable)
    }

    func toRequestEntry() -> [String: String] {
        [
            "promotionId": String(promotionId),
            "promotionType": String(promotionType),
            "assetId": String(assetId),
            "oldPromotionId": oldPromotionId,
            "orgId": String(orgId),
        ]
    }
}

/// 优惠项详情；仅比价预估使用其中的积分抵扣金额。
private struct WasherPromotionDetail: Decodable {
    let discountPrice: Double?

    private enum CodingKeys: String, CodingKey {
        case discountPrice
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        discountPrice = container.flashDouble(.discountPrice)
    }
}

private let oldPromotionId = "3482"
private let promotionTypeForbidden = "4"
private let promoPointsType = 8