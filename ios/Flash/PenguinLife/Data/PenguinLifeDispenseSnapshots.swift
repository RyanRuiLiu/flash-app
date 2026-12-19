import Foundation

private let dispenseSnapshotsLogger = FlashLogger(name: "PenguinLifeDispenseSnapshots")

/// `goods/normal/details` 开阀前快照。
struct PenguinLifeGoodsDetailSnapshot: Equatable {
    let goodsId: String
    let name: String?
    let imei: String?
    let orgId: String?
    let shopId: String?
    let deviceErrorCode: String?
    let deviceErrorMsg: String?
    let categoryCode: String?
    let payment: String?
    let supportAppUserFinish: Bool
    let flowmeter: Int?
}

/// `goods/normal/skus` 选定饮水 SKU 快照。
struct PenguinLifeGoodsSkuSnapshot: Equatable {
    let goodsId: String
    let skuId: String
    let name: String?
    let billingRate: String?
}

/// `goods/water/unlock` 快照。
struct PenguinLifeWaterUnlockSnapshot: Equatable {
    let msgId: String
    let orderNo: String
}

/// `machine/msg/sync` 快照。
struct PenguinLifeWaterMsgSyncSnapshot: Equatable {
    let state: String?
    let code: String?
}

/// `goods/water/sync` 快照。
struct PenguinLifeWaterSyncSnapshot: Equatable {
    let status: Int?
    let workStatus: Int?
    let amount: String?
    let identify: String?
}

/// `order/afterPay/creating` 快照。
struct PenguinLifeAfterPayCreatingSnapshot: Equatable {
    let orderId: String
    let orderNo: String
    let orderStatus: Int
    let payType: String
}

/// `order/sync` 快照。
struct PenguinLifeOrderSyncSnapshot: Equatable {
    let code: String
    let messageId: String
}

/// 静默后付准备产物：unlock promotions 第三项的积分取值。
struct PenguinLifeWaterQuietPrepOutcome: Equatable {
    let usePointsInPromotions: Bool
}

/// 饮水 SKU 选型：`feature` 含「饮水」优先，否则首项。
func selectWaterSkuItem(_ items: [PenguinLifeGoodsSkuDto]) -> PenguinLifeGoodsSkuDto? {
    items.first { dto in dto.feature?.contains(waterFeatureKeyword) == true } ?? items.first
}

private let waterFeatureKeyword = "饮水"

private struct PenguinLifeSkuExtAttrDto: Decodable {
    struct Level: Decodable {
        let price: String?
    }

    let flowmeter: Int?
    let level: [Level]?
}

/// 解析详情 `extAttr.flowmeter`：`1` 为流量计（元/L），否则元/秒。
func parseGoodsDetailFlowmeter(_ extAttr: String?) -> Int? {
    guard let raw = extAttr?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
        return nil
    }
    do {
        return try PenguinLifeJson.decode(PenguinLifeSkuExtAttrDto.self, from: Data(raw.utf8)).flowmeter
    } catch {
        OperationTrace.failure(dispenseSnapshotsLogger, error, "商品详情 flowmeter 解析失败")
        return nil
    }
}

/// 解析 `skus[].extAttr.level[0].price`；缺省为 nil。
func parseSkuBillingRate(_ extAttr: String?) -> String? {
    guard let raw = extAttr?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
        return nil
    }
    do {
        return try PenguinLifeJson.decode(PenguinLifeSkuExtAttrDto.self, from: Data(raw.utf8))
            .level?.first?.price
    } catch {
        OperationTrace.failure(dispenseSnapshotsLogger, error, "SKU 价格解析失败")
        return nil
    }
}

extension PenguinLifeGoodsDetailDto {
    func toGoodsDetailSnapshot() -> PenguinLifeGoodsDetailSnapshot {
        PenguinLifeGoodsDetailSnapshot(
            goodsId: String(goodsId),
            name: name,
            imei: imei,
            orgId: orgId.map { String($0) },
            shopId: shopId,
            deviceErrorCode: deviceErrorCode,
            deviceErrorMsg: deviceErrorMsg,
            categoryCode: categoryCode,
            payment: payment,
            supportAppUserFinish: supportAppUserFinish,
            flowmeter: parseGoodsDetailFlowmeter(extAttr)
        )
    }
}

extension PenguinLifeGoodsSkuDto {
    func toGoodsSkuSnapshot(goodsId: String) -> PenguinLifeGoodsSkuSnapshot {
        PenguinLifeGoodsSkuSnapshot(
            goodsId: goodsId,
            skuId: String(skuId),
            name: name,
            billingRate: parseSkuBillingRate(extAttr)
        )
    }
}

extension PenguinLifeWaterUnlockDto {
    func toWaterUnlockSnapshot() throws -> PenguinLifeWaterUnlockSnapshot {
        let resolvedMsgId = (msgId ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedOrderNo = (orderNo ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !resolvedMsgId.isEmpty, !resolvedOrderNo.isEmpty else {
            throw PenguinLifeError.network("unlock data 缺少 msgId/orderNo")
        }
        return PenguinLifeWaterUnlockSnapshot(msgId: resolvedMsgId, orderNo: resolvedOrderNo)
    }
}

extension PenguinLifeWaterMsgSyncDto {
    func toWaterMsgSyncSnapshot() -> PenguinLifeWaterMsgSyncSnapshot {
        PenguinLifeWaterMsgSyncSnapshot(state: state, code: code)
    }
}

extension PenguinLifeWaterSyncDto {
    func toWaterSyncSnapshot() -> PenguinLifeWaterSyncSnapshot {
        PenguinLifeWaterSyncSnapshot(status: status, workStatus: workStatus, amount: amount, identify: identify)
    }
}

extension PenguinLifeAfterPayCreatingDto {
    func toAfterPayCreatingSnapshot() -> PenguinLifeAfterPayCreatingSnapshot {
        PenguinLifeAfterPayCreatingSnapshot(
            orderId: orderId ?? "",
            orderNo: orderNo ?? "",
            orderStatus: orderStatus ?? 0,
            payType: payType ?? ""
        )
    }
}

extension PenguinLifeOrderSyncDto {
    func toOrderSyncSnapshot() -> PenguinLifeOrderSyncSnapshot {
        PenguinLifeOrderSyncSnapshot(code: code ?? "", messageId: messageId ?? "")
    }
}