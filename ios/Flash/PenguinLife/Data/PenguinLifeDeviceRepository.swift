import Foundation

/// 设备域仓库契约：扫码识别、洗衣机设备快照、SKU、附加商品、店铺轮廓。
///
/// 首阶段（底座 + 洗衣机核心链路）不包含饮水相关接口。
protocol PenguinLifeDeviceRepository {
    /// 扫码识别设备（`goods/scan/v2`）：请求键为二维码参数名（NQT/IMEI/SN）。
    func fetchScanV2(idTypeKey: String, idValue: String) async throws -> PenguinLifeScanV2Result

    /// 洗衣机设备快照（`goods/normal/details`，categoryCode=00）。
    func fetchWasherDevice(goodsId: String) async throws -> PenguinLifeWasherDevice

    /// 洗衣机 SKU 列表；列表为空按停用处理。
    func fetchWasherSkus(goodsId: String) async throws -> [PenguinLifeWasherSku]

    /// 附加商品列表（`goods/attachList/v3`）。
    func fetchWasherAttachItems(goodsId: String) async throws -> [PenguinLifeWasherAttachItem]

    /// 店铺轮廓：开阀 risk 头的经纬度。
    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot
}

/// 设备域仓库实现。
final class PenguinLifeDeviceRepositoryImpl: PenguinLifeDeviceRepository {
    private let remote: PenguinLifeRemoteDataSource

    init(remote: PenguinLifeRemoteDataSource) {
        self.remote = remote
    }

    func fetchScanV2(idTypeKey: String, idValue: String) async throws -> PenguinLifeScanV2Result {
        let envelope = try await remote.goodsScanV2(fields: [idTypeKey: idValue]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeScanV2Dto.self).toScanV2Result()
    }

    func fetchWasherDevice(goodsId: String) async throws -> PenguinLifeWasherDevice {
        let envelope = try await remote.goodsNormalDetails(fields: [
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeGoodsDetailDto.self).toWasherDevice()
    }

    func fetchWasherSkus(goodsId: String) async throws -> [PenguinLifeWasherSku] {
        let envelope = try await remote.goodsNormalSkus(fields: [
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        guard let data = envelope.data, data != .null else {
            throw PenguinLifeError.business(code: envelope.code, message: envelope.msg ?? "")
        }
        let items: [PenguinLifeGoodsSkuDto]
        do {
            items = try PenguinLifeJson.decode([PenguinLifeGoodsSkuDto].self, from: data)
        } catch {
            throw PenguinLifeError.network("响应数据解析失败")
        }
        if items.isEmpty {
            throw PenguinLifeError.business(code: 4111, message: "设备停用")
        }
        return items.map { $0.toWasherSku() }
    }

    func fetchWasherAttachItems(goodsId: String) async throws -> [PenguinLifeWasherAttachItem] {
        let envelope = try await remote.goodsAttachListV3(fields: [
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        guard let data = envelope.data, data != .null else {
            throw PenguinLifeError.business(code: envelope.code, message: envelope.msg ?? "")
        }
        let items: [PenguinLifeWasherAttachItemDto]
        do {
            items = try PenguinLifeJson.decode([PenguinLifeWasherAttachItemDto].self, from: data)
        } catch {
            throw PenguinLifeError.network("响应数据解析失败")
        }
        return items.map { $0.toDomain() }
    }

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot {
        let envelope = try await remote.shopOutlineV2(fields: [
            PenguinLifeApiConfig.fieldOrgId: String(orgId),
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeShopOutlineDto.self).toShopOutlineSnapshot()
    }
}