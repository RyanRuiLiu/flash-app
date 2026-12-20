import Foundation

// MARK: - 领域模型

/// `goods/normal/details` 的洗衣机快照。
struct PenguinLifeWasherDevice: Equatable {
    let goodsId: String
    let name: String?
    let categoryCode: String
    let imei: String?
    let orgId: String?
    let shopId: String?
    let machineId: String?
    let payment: String?
    let tradeMain: Int?
    let payTypes: [Int]
    let deviceErrorCode: String?
    let deviceErrorMsg: String?
    let announcementContent: String?
}

/// 洗衣机 SKU（`goods/normal/skus`）。
struct PenguinLifeWasherSku: Equatable {
    let skuId: String
    let name: String?
    let feature: String?
    let price: String?
    let discountPrice: String?
    let vipDiscountPrice: String?
    let unit: String?
    let attach: Int?
    let defaultModel: Bool
    let scanAvailable: Bool
    let stockState: Int?
    let extAttrJson: String?
}

/// 附加商品（`goods/attachList/v3`）；`copies` 作为下单 `amount`，不做数量加减。
struct PenguinLifeWasherAttachItem: Equatable {
    let goodsId: String
    let skuId: String
    let categoryCode: String?
    let categoryName: String?
    let name: String?
    let price: String?
    let isDefault: Bool
    let copies: Int
    let description: String?
}

/// `trade/preview/v4` 领域快照；`tradeType=1` 主 SKU，`2` 组合单。
struct PenguinLifeWasherPreview: Equatable {
    let tradeType: Int
    let originPrice: String?
    let discountPrice: String?
    let realPrice: String?
    let items: [PenguinLifeWasherPreviewItem]
    let promotionsJson: String?
}

/// 预览商品项；`goodsCategory=00` 为主洗衣机，`1001`/`1002` 为附加商品。
struct PenguinLifeWasherPreviewItem: Equatable {
    let goodsId: String
    let skuId: String
    let goodsCategory: String?
    let name: String?
    let realPrice: String?
    let amount: String?
}

/// `trade/create` 领域结果；组合单时 `combineNo` 非空，`subOrders` 为子订单。
struct PenguinLifeWasherCreatedOrder: Equatable {
    let tradeType: Int
    let tradeNo: String
    let orderId: String?
    let combineNo: String?
    let subOrders: [PenguinLifeWasherSubOrder]
}

/// 组合单子订单。
struct PenguinLifeWasherSubOrder: Equatable {
    let tradeType: Int
    let tradeNo: String
    let orderId: String
}

/// `trade/combine/detail` 领域快照；洗衣机子订单按 `goodsCategory=00` 识别。
struct PenguinLifeWasherCombineDetail: Equatable {
    let combineNo: String
    let washerOrder: PenguinLifeWasherOrderSnapshot?
    let addonOrders: [PenguinLifeWasherOrderSnapshot]
}

/// `orderStatus` 取值：0=待支付、1=已失效、2=使用中、3=已完成、4=退款中、5=已退款。
enum PenguinLifeWasherOrderStatus {
    static let pending = 0
    static let invalid = 1
    static let running = 2
    static let completed = 3
    static let refunding = 4
    static let refunded = 5

    /// 订单已终结（不可再进入使用中）：已失效、已完成、已退款。
    static func isTerminal(_ status: Int) -> Bool {
        status == invalid || status == completed || status == refunded
    }
}

/// 单个订单/子订单的运行快照。
struct PenguinLifeWasherOrderSnapshot: Equatable {
    let orderNo: String
    let orderId: String?
    let orderType: Int?
    let orderStatus: Int?
    let completeTime: String?
    let machineFunctionName: String?
    let markMinutes: Int?
    let payPrice: String?
    let itemCategories: [String]
}

/// 支付渠道；支付宝为 `method=13`。
struct PenguinLifeWasherPayChannel: Equatable {
    let method: Int
    let methodName: String?
    let defaultFlag: Bool
    let useStatus: Bool
    let sort: Int?
}

/// `pay/unify/prePay` 结果。
struct PenguinLifeWasherPrePay: Equatable {
    let exist: Bool
    let prepayParam: String
    let payTypeList: [Int]?
    let payNo: String?
    let gateway: String?
}

/// `trade/check_device_status` 结果；`msgId` 用于 `machine/sync` 轮询。
struct PenguinLifeWasherHealth: Equatable {
    let msgId: String?
    let health: Bool
    let faultDesc: String?
}

/// `trade/device/find_fault` 成功信封 `data`；官方语义以 `ifFault` 判定故障。
struct PenguinLifeWasherDeviceFaultDto: Decodable {
    let faultDesc: String?
    let solution: String?
    let ifFault: Bool?

    private enum CodingKeys: String, CodingKey {
        case faultDesc, solution, ifFault
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        faultDesc = container.flashString(.faultDesc)
        solution = container.flashString(.solution)
        ifFault = container.flashBool(.ifFault)
    }
}

// MARK: - DTO → 领域映射

extension PenguinLifeGoodsDetailDto {
    func toWasherDevice() -> PenguinLifeWasherDevice {
        PenguinLifeWasherDevice(
            goodsId: String(goodsId),
            name: name,
            categoryCode: categoryCode ?? "",
            imei: imei,
            orgId: orgId.map { String($0) },
            shopId: shopId,
            machineId: machineId,
            payment: payment,
            tradeMain: tradeMain,
            payTypes: payTypes ?? [],
            deviceErrorCode: deviceErrorCode,
            deviceErrorMsg: deviceErrorMsg,
            announcementContent: announcementContent
        )
    }
}

extension PenguinLifeGoodsSkuDto {
    func toWasherSku() -> PenguinLifeWasherSku {
        PenguinLifeWasherSku(
            skuId: String(skuId),
            name: name,
            feature: feature,
            price: price,
            discountPrice: discountPrice,
            vipDiscountPrice: vipDiscountPrice,
            unit: unit,
            attach: attach,
            defaultModel: defaultModel == true,
            scanAvailable: scanAvailable != false,
            stockState: stockState,
            extAttrJson: extAttr
        )
    }
}

extension PenguinLifeWasherAttachItemDto {
    func toDomain() -> PenguinLifeWasherAttachItem {
        PenguinLifeWasherAttachItem(
            goodsId: String(goodsId),
            skuId: String(skuId),
            categoryCode: categoryCode,
            categoryName: categoryName,
            name: name,
            price: price,
            isDefault: isDefault,
            copies: copies,
            description: description
        )
    }
}

extension PenguinLifeWasherPreviewDto {
    func toDomain() -> PenguinLifeWasherPreview {
        PenguinLifeWasherPreview(
            tradeType: tradeType,
            originPrice: originPrice,
            discountPrice: discountPrice,
            realPrice: realPrice,
            items: items.map { $0.toDomain() },
            promotionsJson: promotions.isEmpty ? nil : Self.encodePromotions(promotions)
        )
    }

    private static func encodePromotions(_ promotions: [JSONValue]) -> String? {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let data = try? encoder.encode(promotions) else { return nil }
        return String(data: data, encoding: .utf8)
    }
}

extension PenguinLifeWasherPreviewItemDto {
    func toDomain() -> PenguinLifeWasherPreviewItem {
        PenguinLifeWasherPreviewItem(
            goodsId: String(goodsId),
            skuId: String(skuId),
            goodsCategory: goodsCategory,
            name: skuNameForOther ?? skuName,
            realPrice: realPrice,
            amount: amount
        )
    }
}

extension PenguinLifeWasherCreateDto {
    func toWasherCreatedOrder() -> PenguinLifeWasherCreatedOrder {
        PenguinLifeWasherCreatedOrder(
            tradeType: tradeType,
            tradeNo: tradeNo,
            orderId: orderId,
            combineNo: combineNo,
            subOrders: tradeCreateResultDtos.map { subOrder in
                PenguinLifeWasherSubOrder(
                    tradeType: subOrder.tradeType,
                    tradeNo: subOrder.tradeNo,
                    orderId: subOrder.orderId
                )
            }
        )
    }
}

extension PenguinLifeWasherCombineDetailDto {
    func toCombineDetail(combineNo: String) -> PenguinLifeWasherCombineDetail {
        let snapshots = tradeOrders.map { $0.toSnapshot() }
        let washerOrder = snapshots.first { snapshot in
            snapshot.itemCategories.contains(PenguinLifeApiConfig.categoryCodeWasher)
        }
        return PenguinLifeWasherCombineDetail(
            combineNo: combineNo,
            washerOrder: washerOrder,
            addonOrders: snapshots.filter { $0.orderNo != washerOrder?.orderNo }
        )
    }
}

private extension PenguinLifeWasherCombineOrderDto {
    func toSnapshot() -> PenguinLifeWasherOrderSnapshot {
        PenguinLifeWasherOrderSnapshot(
            orderNo: orderNo,
            orderId: orderNo,
            orderType: orderType,
            orderStatus: oldOrder?.orderStatus ?? status,
            completeTime: tradeOrderItems.compactMap { $0.compleTime?.trimmedNonBlank }.first,
            machineFunctionName: tradeOrderItems.compactMap { $0.skuName }.first,
            markMinutes: tradeOrderItems.compactMap { $0.skuInfo.markMinutesFromSkuInfo() }.first,
            payPrice: realPrice ?? tradeOrderItems.compactMap { $0.realPrice }.first,
            itemCategories: tradeOrderItems.compactMap { $0.goodsCategory }
        )
    }
}

extension PenguinLifeWasherOrderDto {
    func toOrderSnapshot() -> PenguinLifeWasherOrderSnapshot {
        let resolvedId = id?.trimmedNonBlank
        let resolvedOrderNo = orderNo?.trimmedNonBlank ?? resolvedId ?? ""
        let resolvedCompleteTime =
            completeTime?.trimmedNonBlank
                ?? tradeOrderItem.compactMap { $0.compleTime?.trimmedNonBlank }.first
        return PenguinLifeWasherOrderSnapshot(
            orderNo: resolvedOrderNo,
            orderId: resolvedId ?? resolvedOrderNo.trimmedNonBlank,
            orderType: orderType,
            orderStatus: orderStatus,
            completeTime: resolvedCompleteTime,
            machineFunctionName: machineFunctionName,
            markMinutes: markMinutes,
            payPrice: payPrice,
            itemCategories: tradeOrderItem.compactMap { $0.goodsCategory }
        )
    }
}

extension PenguinLifeWasherPayChannelDto {
    func toPayChannel() -> PenguinLifeWasherPayChannel {
        PenguinLifeWasherPayChannel(
            method: method,
            methodName: methodName,
            defaultFlag: defaultFlag,
            useStatus: useStatus,
            sort: sort
        )
    }
}

extension PenguinLifeWasherPrePayDto {
    func toPrePay() -> PenguinLifeWasherPrePay {
        PenguinLifeWasherPrePay(
            exist: exist,
            prepayParam: prepayParam,
            payTypeList: payTypeList,
            payNo: payNo,
            gateway: gateway
        )
    }
}

extension PenguinLifeWasherHealthDto {
    func toHealth() -> PenguinLifeWasherHealth {
        PenguinLifeWasherHealth(msgId: msgId, health: health, faultDesc: faultDesc)
    }
}

/// skuInfo 可能是内联对象或 JSON 字符串，统一提取 markMinutes。
extension Optional where Wrapped == JSONValue {
    func markMinutesFromSkuInfo() -> Int? {
        guard let value = self else { return nil }
        switch value {
        case .object(let object):
            switch object["markMinutes"] {
            case .number(let number):
                return NSDecimalNumber(decimal: number).intValue
            case .string(let text):
                return Int(text)
            default:
                return nil
            }
        case .string(let text):
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else { return nil }
            do {
                return try PenguinLifeJson.decode(MarkMinutesDto.self, from: Data(trimmed.utf8)).markMinutes
            } catch {
                OperationTrace.failure(
                    FlashLogger(name: "PenguinLifeWasherOrderMapping"),
                    error,
                    "skuInfo markMinutes 解析失败"
                )
                return nil
            }
        default:
            return nil
        }
    }
}

private struct MarkMinutesDto: Decodable {
    let markMinutes: Int?

    private enum CodingKeys: String, CodingKey {
        case markMinutes
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        markMinutes = container.flashInt(.markMinutes)
    }
}