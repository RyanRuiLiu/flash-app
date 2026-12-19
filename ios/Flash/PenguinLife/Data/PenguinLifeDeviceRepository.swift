import Foundation

/// 设备域仓库契约：扫码识别、设备详情、SKU、附加商品、店铺轮廓、准入检查与后付渠道。
protocol PenguinLifeDeviceRepository {
    /// details 快照（开阀准入与状态展示共用）。
    func fetchGoodsDetail(goodsId: String) async throws -> PenguinLifeGoodsDetailSnapshot

    /// 扫码识别设备（`goods/scan/v2`）：请求键为二维码参数名（NQT/IMEI/SN）。
    func fetchScanV2(idTypeKey: String, idValue: String) async throws -> PenguinLifeScanV2Result

    /// 洗衣机设备快照（`goods/normal/details`，categoryCode=00）。
    func fetchWasherDevice(goodsId: String) async throws -> PenguinLifeWasherDevice

    /// 洗衣机 SKU 列表；列表为空按停用处理。
    func fetchWasherSkus(goodsId: String) async throws -> [PenguinLifeWasherSku]

    /// 附加商品列表（`goods/attachList/v3`）。
    func fetchWasherAttachItems(goodsId: String) async throws -> [PenguinLifeWasherAttachItem]

    /// 饮水 SKU 选型（`feature` 含「饮水」优先）；列表为空按停用处理。
    func fetchWaterSku(goodsId: String) async throws -> PenguinLifeGoodsSkuSnapshot

    /// 店铺轮廓：开阀 risk 头的经纬度。
    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot

    /// 用户风控检查：data 布尔，true 表示风险用户。
    func checkUserIsRisk() async throws -> Bool

    /// 下单定位检查：data 布尔，true 表示需要定位校验。
    func isCheckLocation(imei: String, orgId: Int64) async throws -> Bool

    /// 后付渠道确认（列表空 / 缺 method 仍视为成功）。
    func fetchAfterPayChannels(imei: String, orgId: Int64) async throws

    /// 添加后付渠道（method 固定走设备后付）。
    func addAfterPayChannel(method: Int) async throws
}

/// 设备域仓库实现。
final class PenguinLifeDeviceRepositoryImpl: PenguinLifeDeviceRepository {
    private let remote: PenguinLifeRemoteDataSource

    init(remote: PenguinLifeRemoteDataSource) {
        self.remote = remote
    }

    func fetchGoodsDetail(goodsId: String) async throws -> PenguinLifeGoodsDetailSnapshot {
        let envelope = try await remote.goodsNormalDetails(fields: [
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeGoodsDetailDto.self).toGoodsDetailSnapshot()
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

    func fetchWaterSku(goodsId: String) async throws -> PenguinLifeGoodsSkuSnapshot {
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
        guard let selected = selectWaterSkuItem(items) else {
            throw PenguinLifeError.business(code: 4111, message: "设备停用")
        }
        return selected.toGoodsSkuSnapshot(goodsId: goodsId)
    }

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot {
        let envelope = try await remote.shopOutlineV2(fields: [
            PenguinLifeApiConfig.fieldOrgId: String(orgId),
            PenguinLifeApiConfig.fieldGoodsId: goodsId,
        ]).get()
        try envelope.requireSuccess()
        return try envelope.requireData(PenguinLifeShopOutlineDto.self).toShopOutlineSnapshot()
    }

    func checkUserIsRisk() async throws -> Bool {
        let envelope = try await remote.checkUserIsRisk(fields: [:]).get()
        try envelope.requireSuccess()
        return envelope.decodeBooleanData() ?? false
    }

    func isCheckLocation(imei: String, orgId: Int64) async throws -> Bool {
        let envelope = try await remote.isCheckLocation(fields: [
            PenguinLifeApiConfig.fieldCategoryCode: PenguinLifeApiConfig.categoryCodeWaterDispenser,
            PenguinLifeApiConfig.fieldImeiLower: imei,
            PenguinLifeApiConfig.fieldOrgId: String(orgId),
        ]).get()
        try envelope.requireSuccess()
        return envelope.decodeBooleanData() ?? false
    }

    func fetchAfterPayChannels(imei: String, orgId: Int64) async throws {
        let envelope = try await remote.afterPay(fields: [
            PenguinLifeApiConfig.fieldImeiLower: imei,
            PenguinLifeApiConfig.fieldUseTicket: "1",
            PenguinLifeApiConfig.fieldShopId: String(orgId),
            PenguinLifeApiConfig.fieldGoodsCategory: PenguinLifeApiConfig.categoryCodeWaterDispenser,
        ]).get()
        try envelope.requireSuccess()
    }

    func addAfterPayChannel(method: Int) async throws {
        let envelope = try await remote.addUserAfterPayChannel(fields: [
            PenguinLifeApiConfig.fieldMethod: String(method),
        ]).get()
        try envelope.requireSuccess()
    }
}