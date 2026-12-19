import Foundation

private let waterSyncLogger = FlashLogger(name: "PenguinLifeWaterSyncRepository")

/// unlock 请求体（管线组装）。
struct PenguinLifeWaterUnlockRequest: Equatable {
    let skuId: String
    let imei: String
    let lat: Double
    let lng: Double
    let promotionsJson: String
}

/// 开停水 HTTP 仓库契约：unlock / msg 同步 / water 同步 / 结束 / 后付订单同步。
protocol PenguinLifeWaterSyncRepository: AnyObject {
    /// 开阀前预同步：data 缺失按失败（设备状态未知不放行）。
    func preSyncWater(skuId: String) async throws -> PenguinLifeWaterSyncSnapshot

    /// unlock：skuId + promotions，经纬度走 OrderRisk 六头。
    func unlock(request: PenguinLifeWaterUnlockRequest) async throws -> PenguinLifeWaterUnlockSnapshot

    /// 开阀指令回执轮询：data 可为 null（设备未上报）。
    func msgSync(msgId: String) async throws -> PenguinLifeWaterMsgSyncSnapshot?

    /// 出水中轮询：data 可为 null（立即重试）。
    func waterSync(skuId: String) async throws -> PenguinLifeWaterSyncSnapshot?

    /// 结束用水：`data:true`，不强制解析。
    func endWater(goodsId: String) async throws

    /// 后付订单进入 creating。
    func createAfterPay(orderNo: String) async throws -> PenguinLifeAfterPayCreatingSnapshot

    /// 后付订单同步回执。
    func orderSync(orderNo: String, payType: String) async throws -> PenguinLifeOrderSyncSnapshot?

    /// 开阀指令回执确认：轮询 msg/sync 至 ok 或开阀码；超时返回 false。
    func awaitMsgSyncAck(msgId: String) async -> Bool
}

/// 开停水 HTTP 仓库实现。
final class PenguinLifeWaterSyncRepositoryImpl: PenguinLifeWaterSyncRepository {
    private let remote: PenguinLifeRemoteDataSource

    init(remote: PenguinLifeRemoteDataSource) {
        self.remote = remote
    }

    func preSyncWater(skuId: String) async throws -> PenguinLifeWaterSyncSnapshot {
        let envelope = try await remote.goodsWaterSync(fields: [
            PenguinLifeApiConfig.fieldSkuId: skuId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeWaterSyncDto.self).toWaterSyncSnapshot()
    }

    func unlock(request: PenguinLifeWaterUnlockRequest) async throws -> PenguinLifeWaterUnlockSnapshot {
        let envelope = try await remote.goodsWaterUnlock(
            fields: [
                PenguinLifeApiConfig.fieldSkuId: request.skuId,
                PenguinLifeApiConfig.fieldPromotions: request.promotionsJson,
            ],
            risk: PenguinLifeOrderRisk(
                imei: request.imei,
                lat: String(request.lat),
                lng: String(request.lng)
            )
        ).get()
        try envelope.requireSuccess()
        guard let dto = try envelope.requireOptionalData(PenguinLifeWaterUnlockDto.self) else {
            throw PenguinLifeError.network("unlock data 缺少 msgId/orderNo")
        }
        return try dto.toWaterUnlockSnapshot()
    }

    func msgSync(msgId: String) async throws -> PenguinLifeWaterMsgSyncSnapshot? {
        let envelope = try await remote.machineMsgSync(fields: [
            PenguinLifeApiConfig.fieldMsgId: msgId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireOptionalData(PenguinLifeWaterMsgSyncDto.self)?.toWaterMsgSyncSnapshot()
    }

    func waterSync(skuId: String) async throws -> PenguinLifeWaterSyncSnapshot? {
        let envelope = try await remote.goodsWaterSync(fields: [
            PenguinLifeApiConfig.fieldSkuId: skuId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireOptionalData(PenguinLifeWaterSyncDto.self)?.toWaterSyncSnapshot()
    }

    func endWater(goodsId: String) async throws {
        let envelope = try await remote.goodsEndWater(fields: [
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
    }

    func createAfterPay(orderNo: String) async throws -> PenguinLifeAfterPayCreatingSnapshot {
        let envelope = try await remote.orderAfterPayCreating(fields: [
            PenguinLifeApiConfig.fieldOrderNo: orderNo,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeAfterPayCreatingDto.self).toAfterPayCreatingSnapshot()
    }

    func orderSync(orderNo: String, payType: String) async throws -> PenguinLifeOrderSyncSnapshot? {
        let envelope = try await remote.orderSync(fields: [
            PenguinLifeApiConfig.fieldOrderNo: orderNo,
            PenguinLifeApiConfig.fieldPayType: payType,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireOptionalData(PenguinLifeOrderSyncDto.self)?.toOrderSyncSnapshot()
    }

    func awaitMsgSyncAck(msgId: String) async -> Bool {
        let deadline = Date().timeIntervalSince1970 * 1000 + Self.msgSyncTimeoutMs
        while Date().timeIntervalSince1970 * 1000 < deadline {
            if Task.isCancelled {
                return false
            }
            do {
                if let snapshot = try await msgSync(msgId: msgId),
                   isMsgSyncSuccess(state: snapshot.state, code: snapshot.code) {
                    return true
                }
            } catch is CancellationError {
                return false
            } catch {
                OperationTrace.failure(waterSyncLogger, error, "msgSync 轮询失败")
            }
            try? await Task.sleep(nanoseconds: Self.msgSyncPollMs * 1_000_000)
        }
        return false
    }

    private static let msgSyncPollMs: UInt64 = 1_000
    private static let msgSyncTimeoutMs: Double = 15_000
}