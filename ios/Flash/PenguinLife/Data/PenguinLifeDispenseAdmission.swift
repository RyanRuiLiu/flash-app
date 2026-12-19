import Foundation

private let dispenseAdmissionLogger = FlashLogger(name: "PenguinLifeDispenseAdmission")

/// 设备会话准入成功后的事实数据（details + skus + 店铺轮廓 + 入口预同步）。
struct PenguinLifeDeviceSessionFacts: Equatable {
    let goodsId: String
    let displayName: String
    let billingRate: String?
    let flowmeter: Int?
    let skuId: String
    let imei: String
    let orgId: Int64
    let shopId: String
    let lat: Double
    let lng: Double
    let usePointsDiscount: Bool
    let admissionMode: PenguinLifeWaterAdmissionMode
}

/// 饮水后付入口分支：workStatus 区分自己的未结束会话与空闲。
enum PenguinLifeWaterAdmissionMode: Equatable {
    /// 入口 water/sync 无会话：走完整开阀链。
    case fresh
    /// 入口 water/sync workStatus=2：自己的未结束会话，跳过开阀直接进入 Running 轮询。
    case resume
}

/// 准入被拦截（设备硬不可用 / 他用忙碌 / 资料缺失）。
struct PenguinLifeAdmissionBlockedError: Error, LocalizedError, Equatable {
    let message: String

    var errorDescription: String? { message }

    init(_ message: String) {
        self.message = message
    }
}

/// details 内可校验的后付身份。
struct PenguinLifeWaterAdmissionIdentity: Equatable {
    let orgId: Int64
    let imei: String
    let shopId: String
}

private enum PenguinLifeAdmissionConstants {
    static let workStatusResume = 2
    static let workStatusBusy = 3
    static let fallbackCoordinate = 0.0
}

/// 非饮水机设备（开阀准入与扫码页共用）。
let penguinLifeUnsupportedDeviceTypeMessage = "暂不支持该设备类型"

/// 店铺轮廓经纬度；缺失或失败回退 0.0（风险头仍需数值）。
func resolveOutlineCoordinates(
    deviceRepository: PenguinLifeDeviceRepository,
    orgId: Int64,
    goodsId: String
) async throws -> (Double, Double) {
    do {
        let outline = try await deviceRepository.fetchShopOutline(orgId: orgId, goodsId: goodsId)
        if let lat = outline.lat, let lng = outline.lng {
            return (lat, lng)
        }
        return (PenguinLifeAdmissionConstants.fallbackCoordinate, PenguinLifeAdmissionConstants.fallbackCoordinate)
    } catch let error as CancellationError {
        throw error
    } catch {
        OperationTrace.failure(dispenseAdmissionLogger, error, "店铺轮廓获取失败，回退零坐标")
        return (PenguinLifeAdmissionConstants.fallbackCoordinate, PenguinLifeAdmissionConstants.fallbackCoordinate)
    }
}

/// 入口 water/sync：官方区分自己的会话与他人忙碌。
///
/// | workStatus | 含义 | 行为 |
/// |------------|------|------|
/// | `2` | 自己的未结束用水 | Resume（跳过开阀 5–11） |
/// | `3` | 设备工作中（非本会话可续） | 拦截「设备工作中」 |
/// | 其它 | 空闲可开阀 | Fresh |
func resolveWaterAdmissionMode(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    skuId: String
) async throws -> PenguinLifeWaterAdmissionMode {
    let sync = try await waterSyncRepository.preSyncWater(skuId: skuId)
    switch sync.workStatus {
    case PenguinLifeAdmissionConstants.workStatusResume:
        return .resume
    case PenguinLifeAdmissionConstants.workStatusBusy:
        throw PenguinLifeAdmissionBlockedError(admissionBusyMessage)
    default:
        return .fresh
    }
}

private let admissionBusyMessage = "设备工作中"

/// 后付身份校验：payment=after 且 orgId/imei/shopId 齐全。
func validateAfterPaymentIdentity(
    _ snapshot: PenguinLifeGoodsDetailSnapshot
) throws -> PenguinLifeWaterAdmissionIdentity {
    guard snapshot.payment == "after" else {
        throw PenguinLifeAdmissionBlockedError(validationPaymentNotAfter)
    }
    guard let orgIdRaw = snapshot.orgId, let orgId = Int64(orgIdRaw) else {
        throw PenguinLifeAdmissionBlockedError(validationMissingOrgId)
    }
    guard let imei = snapshot.imei?.trimmedNonBlank else {
        throw PenguinLifeAdmissionBlockedError(validationMissingImei)
    }
    guard let shopId = snapshot.shopId?.trimmedNonBlank else {
        throw PenguinLifeAdmissionBlockedError(validationMissingShopId)
    }
    return PenguinLifeWaterAdmissionIdentity(orgId: orgId, imei: imei, shopId: shopId)
}

private let validationPaymentNotAfter = "该设备不支持后付开阀"
private let validationMissingOrgId = "无法获取店铺信息，暂不能开阀"
private let validationMissingImei = "无法获取设备编号，暂不能开阀"
private let validationMissingShopId = "无法获取店铺编号，暂不能开阀"

/// 组装会话事实（不按本地相位拦截：自己 Running 时重复触发走 Resume/幂等）。
func buildSessionFacts(
    snapshot: PenguinLifeGoodsDetailSnapshot,
    sku: PenguinLifeGoodsSkuSnapshot,
    identity: PenguinLifeWaterAdmissionIdentity,
    lat: Double,
    lng: Double,
    usePointsDiscount: Bool,
    admissionMode: PenguinLifeWaterAdmissionMode
) -> PenguinLifeDeviceSessionFacts {
    PenguinLifeDeviceSessionFacts(
        goodsId: snapshot.goodsId,
        displayName: snapshot.name ?? "",
        billingRate: sku.billingRate,
        flowmeter: snapshot.flowmeter,
        skuId: sku.skuId,
        imei: identity.imei,
        orgId: identity.orgId,
        shopId: identity.shopId,
        lat: lat,
        lng: lng,
        usePointsDiscount: usePointsDiscount,
        admissionMode: admissionMode
    )
}

/// Fresh 且 details 软占用：他用（非 Resume）→ 拦截。
func blockFreshIfSoftInUse(
    _ snapshot: PenguinLifeGoodsDetailSnapshot,
    admissionMode: PenguinLifeWaterAdmissionMode
) throws {
    guard admissionMode == .fresh else { return }
    if let softMessage = snapshot.softInUseMessage {
        throw PenguinLifeAdmissionBlockedError(softMessage)
    }
}

/// 完整准入（details → 分路 → 身份 → sku → 轮廓 → 预同步 → 软占用 → 组装事实）。
func runDispenseAdmission(
    deviceRepository: PenguinLifeDeviceRepository,
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    device: PenguinLifeDevice,
    usePointsDiscount: Bool
) async throws -> PenguinLifeDeviceSessionFacts {
    let snapshot = try await deviceRepository.fetchGoodsDetail(goodsId: device.goodsId)
    guard snapshot.isWaterDispenser else {
        throw PenguinLifeAdmissionBlockedError(penguinLifeUnsupportedDeviceTypeMessage)
    }
    if case .blockedTip(let message) = snapshot.goodsRoute {
        throw PenguinLifeAdmissionBlockedError(message)
    }
    let identity = try validateAfterPaymentIdentity(snapshot)
    let sku = try await deviceRepository.fetchWaterSku(goodsId: device.goodsId)
    let coordinates = try await resolveOutlineCoordinates(
        deviceRepository: deviceRepository,
        orgId: identity.orgId,
        goodsId: device.goodsId
    )
    let admissionMode = try await resolveWaterAdmissionMode(
        waterSyncRepository: waterSyncRepository,
        skuId: sku.skuId
    )
    try blockFreshIfSoftInUse(snapshot, admissionMode: admissionMode)
    return buildSessionFacts(
        snapshot: snapshot,
        sku: sku,
        identity: identity,
        lat: coordinates.0,
        lng: coordinates.1,
        usePointsDiscount: usePointsDiscount,
        admissionMode: admissionMode
    )
}