import Foundation

/// 洗衣机订单命令；不做展示用缓存。
protocol PenguinLifeWasherOrderRepository {
    /// 价格测算；`payToken` 非空时（截取模式）支付链会话 token 覆盖本人会话，
    /// `promotionsJson` 为显式选中项（重算），缺省空数组（自动选优）。
    func preview(
        itemsJson: String,
        promotionsJson: String,
        isAutoSelectPromotion: String,
        forbiddenPromotionsJson: String,
        payToken: String?
    ) async throws -> PenguinLifeWasherPreview

    func fetchPayChannels(
        imei: String,
        goodsId: String,
        payPrice: String,
        orgId: String,
        combineOrderStatus: Bool,
        payToken: String?
    ) async throws -> [PenguinLifeWasherPayChannel]

    func fetchAgainPayChannels(
        orderNo: String,
        shopId: String,
        payToken: String?
    ) async throws -> [PenguinLifeWasherPayChannel]

    func checkDevice(goodsId: String) async throws -> PenguinLifeWasherHealth

    func syncMachine(msgId: String) async throws -> Bool

    func checkLocation(imei: String, orgId: String) async throws -> Bool

    func createOrder(
        imei: String,
        categoryCode: String,
        lat: String,
        lng: String,
        itemsJson: String,
        promotionsJson: String,
        payToken: String?
    ) async throws -> PenguinLifeWasherCreatedOrder

    func prepay(
        orderNo: String,
        payType: String,
        againFlag: String,
        payToken: String?
    ) async throws -> PenguinLifeWasherPrePay

    /// 余额支付（0 元单）；成功以回执 `orderId` 非 "-1" 为准。
    func payWithBalance(orderNo: String, payToken: String?) async throws

    func payStatus(orderNo: String, payType: String, payToken: String?) async throws -> Bool

    func deviceIsStart(orderNo: String, payToken: String?) async throws -> Bool

    func fetchOrderDetail(orderId: String, payToken: String?) async throws -> PenguinLifeWasherOrderSnapshot

    /// `order/list` 第 1 页（状态码 500 查询域）条目；洗衣机卡设备状态查询。
    func fetchWasherStatusOrders(pageSize: String, displayTag: String) async throws -> [PenguinLifeWasherOrderListItem]

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot

    func fetchCombineDetail(combineNo: String, payToken: String?) async throws -> PenguinLifeWasherCombineDetail

    /// `trade/device/find_fault` 故障判定；官方语义以 `ifFault` 判定，返回 `faultDesc` 原文。
    func fetchFaultSolution(orderNo: String, payToken: String?) async -> String?
}

/// 洗衣机订单/支付 HTTP 命令。
final class PenguinLifeWasherOrderRepositoryImpl: PenguinLifeWasherOrderRepository {
    private let logger = FlashLogger(name: "PenguinLifeWasherOrderRepositoryImpl")
    private let remote: PenguinLifeRemoteDataSource

    init(remote: PenguinLifeRemoteDataSource) {
        self.remote = remote
    }

    func preview(
        itemsJson: String,
        promotionsJson: String = "[]",
        isAutoSelectPromotion: String = "1",
        forbiddenPromotionsJson: String,
        payToken: String? = nil
    ) async throws -> PenguinLifeWasherPreview {
        let envelope = try await remote.tradePreviewV4(
            fields: [
                PenguinLifeApiConfig.fieldPromotions: promotionsJson,
                PenguinLifeApiConfig.fieldItems: itemsJson,
                PenguinLifeApiConfig.fieldIsAutoSelectPromotion: isAutoSelectPromotion,
                PenguinLifeApiConfig.fieldForbiddenPromotions: forbiddenPromotionsJson,
            ],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWasherPreviewDto.self).toDomain()
    }

    func fetchPayChannels(
        imei: String,
        goodsId: String,
        payPrice: String,
        orgId: String,
        combineOrderStatus: Bool,
        payToken: String? = nil
    ) async throws -> [PenguinLifeWasherPayChannel] {
        let envelope = try await remote.payChannelPrePay(
            fields: [
                PenguinLifeApiConfig.fieldImeiLower: imei,
                PenguinLifeApiConfig.fieldGoodsId: goodsId,
                PenguinLifeApiConfig.fieldHitAd: "0",
                PenguinLifeApiConfig.fieldPayPrice: payPrice,
                PenguinLifeApiConfig.fieldUseTicket: "0",
                PenguinLifeApiConfig.fieldShopId: orgId,
                PenguinLifeApiConfig.fieldCombineOrderStatus: combineOrderStatus ? "true" : "false",
                PenguinLifeApiConfig.fieldConfirmSelectedStatus: "false",
            ],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData([PenguinLifeWasherPayChannelDto].self).map { $0.toPayChannel() }
    }

    func fetchAgainPayChannels(
        orderNo: String,
        shopId: String,
        payToken: String? = nil
    ) async throws -> [PenguinLifeWasherPayChannel] {
        let envelope = try await remote.payChannelAgainPay(
            fields: [
                PenguinLifeApiConfig.fieldOrderNo: orderNo,
                PenguinLifeApiConfig.fieldConfirmSelectedStatus: "false",
                PenguinLifeApiConfig.fieldShopId: shopId,
            ],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData([PenguinLifeWasherPayChannelDto].self).map { $0.toPayChannel() }
    }

    func checkDevice(goodsId: String) async throws -> PenguinLifeWasherHealth {
        let envelope = try await remote.tradeCheckDeviceStatus(fields: [
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWasherHealthDto.self).toHealth()
    }

    func syncMachine(msgId: String) async throws -> Bool {
        let envelope = try await remote.machineSync(fields: [
            PenguinLifeApiConfig.fieldMsgId: msgId,
        ]).get()
        try envelope.requireSuccess()
        return envelope.decodeBooleanData() ?? false
    }

    func checkLocation(imei: String, orgId: String) async throws -> Bool {
        let envelope = try await remote.isCheckLocation(fields: [
            PenguinLifeApiConfig.fieldCategoryCode: PenguinLifeApiConfig.categoryCodeWasher,
            PenguinLifeApiConfig.fieldImeiLower: imei,
            PenguinLifeApiConfig.fieldOrgId: orgId,
        ]).get()
        try envelope.requireSuccess()
        return envelope.decodeBooleanData() ?? false
    }

    func createOrder(
        imei: String,
        categoryCode: String,
        lat: String,
        lng: String,
        itemsJson: String,
        promotionsJson: String,
        payToken: String? = nil
    ) async throws -> PenguinLifeWasherCreatedOrder {
        let envelope = try await remote.tradeCreate(
            fields: [
                PenguinLifeApiConfig.fieldPromotions: promotionsJson,
                PenguinLifeApiConfig.fieldItems: itemsJson,
            ],
            risk: PenguinLifeOrderRisk(imei: imei, lat: lat, lng: lng, categoryCode: categoryCode),
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWasherCreateDto.self).toWasherCreatedOrder()
    }

    func prepay(
        orderNo: String,
        payType: String,
        againFlag: String = "1",
        payToken: String? = nil
    ) async throws -> PenguinLifeWasherPrePay {
        let envelope = try await remote.payUnifyPrepay(
            fields: [
                PenguinLifeApiConfig.fieldOrderNo: orderNo,
                PenguinLifeApiConfig.fieldPayType: payType,
                PenguinLifeApiConfig.fieldAgainFlag: againFlag,
            ],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWasherPrePayDto.self).toPrePay()
    }

    func payWithBalance(orderNo: String, payToken: String? = nil) async throws {
        let envelope = try await remote.payUnifyPay(
            fields: [
                PenguinLifeApiConfig.fieldOrderNo: orderNo,
                PenguinLifeApiConfig.fieldPayType: PenguinLifeWasherPayMethod.balance.payType,
            ],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        let pay = try envelope.requireData(PenguinLifeWasherPayDto.self)
        if pay.orderId == Self.balancePayFailedOrderId {
            throw PenguinLifeError.business(code: envelope.code, message: "余额支付失败")
        }
    }

    func payStatus(orderNo: String, payType: String, payToken: String? = nil) async throws -> Bool {
        let envelope = try await remote.orderPayStatus(
            fields: [
                PenguinLifeApiConfig.fieldOrderNo: orderNo,
                PenguinLifeApiConfig.fieldPayType: payType,
            ],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return envelope.decodeBooleanData() ?? false
    }

    func deviceIsStart(orderNo: String, payToken: String? = nil) async throws -> Bool {
        let envelope = try await remote.machineDeviceIsStart(
            fields: [PenguinLifeApiConfig.fieldOrderNo: orderNo],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return envelope.decodeBooleanData() ?? false
    }

    func fetchOrderDetail(
        orderId: String,
        payToken: String? = nil
    ) async throws -> PenguinLifeWasherOrderSnapshot {
        let envelope = try await remote.orderDetail(
            fields: [PenguinLifeApiConfig.fieldOrderId: orderId],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWasherOrderDto.self).toOrderSnapshot()
    }

    func fetchWasherStatusOrders(
        pageSize: String,
        displayTag: String
    ) async throws -> [PenguinLifeWasherOrderListItem] {
        let envelope = try await remote.orderList(fields: [
            PenguinLifeApiConfig.fieldPage: Self.orderListPage,
            PenguinLifeApiConfig.fieldPageSize: pageSize,
            PenguinLifeApiConfig.fieldOrderStatus: Self.orderStatusPaidQuery,
            PenguinLifeApiConfig.fieldDisplayTag: displayTag,
        ]).get()
        try envelope.requireSuccess()
        return parseWasherOrderListItems(envelope.data)
    }

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot {
        let envelope = try await remote.shopOutlineV2(fields: [
            PenguinLifeApiConfig.fieldOrgId: String(orgId),
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeShopOutlineDto.self).toShopOutlineSnapshot()
    }

    func fetchCombineDetail(
        combineNo: String,
        payToken: String? = nil
    ) async throws -> PenguinLifeWasherCombineDetail {
        let envelope = try await remote.tradeCombineDetail(
            fields: [PenguinLifeApiConfig.fieldCombineNo: combineNo],
            tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
        ).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWasherCombineDetailDto.self).toCombineDetail(combineNo: combineNo)
    }

    func fetchFaultSolution(orderNo: String, payToken: String? = nil) async -> String? {
        do {
            let envelope = try await remote.tradeDeviceFindFault(
                fields: [PenguinLifeApiConfig.fieldOrderNo: orderNo],
                tokenOverride: payToken.map { PenguinLifeTokenOverride(token: $0) }
            ).get()
            try envelope.requireSuccess()
            let fault = try envelope.requireData(PenguinLifeWasherDeviceFaultDto.self)
            // 官方语义：ifFault 判定故障，展示 faultDesc 原文（如「门锁异常」）。
            if fault.ifFault == true {
                if let desc = fault.faultDesc, !desc.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    return desc
                }
                return PenguinLifeWasherSessionCopy.washerFault
            }
            return nil
        } catch {
            OperationTrace.failure(logger, error, "故障查询获取失败")
            return nil
        }
    }

    private static let orderListPage = "1"
    private static let orderStatusPaidQuery = "500"
    private static let balancePayFailedOrderId = "-1"
}