import Foundation

/// `goods/scan/v2` 识别结果：设备 id 与品类。
struct PenguinLifeScanV2Result: Equatable {
    let goodsId: String
    let categoryCode: String
    let categoryName: String?

    /// 是否饮水机（严格：`categoryCode == 04`）。
    var isWaterDispenser: Bool {
        categoryCode == PenguinLifeApiConfig.categoryCodeWaterDispenser
    }
}

/// `shop/outline/v2` 快照：开阀 risk 头经纬度。
struct PenguinLifeShopOutlineSnapshot: Equatable {
    let lat: Double?
    let lng: Double?
}

/// 洗衣机品类码（`goods/normal/details` 的 `categoryCode`）。
let washerCategoryCode = PenguinLifeApiConfig.categoryCodeWasher

/// 设备状态卡条目：同一次 `goods/normal/details` 的展示短文案 + 深链字段。
struct PenguinLifeWasherStatusEntry: Equatable {
    /// 主页 metric 短文案（如「空闲」）。
    let label: String
    /// 机身号。
    let imei: String?
    /// 品类码（洗衣机 `00`）。
    let categoryCode: String?
    /// 原始错误码。
    let deviceErrorCode: String?

    var isWasherCategory: Bool {
        (categoryCode ?? "").trimmingCharacters(in: .whitespacesAndNewlines) == washerCategoryCode
    }
}

extension PenguinLifeScanV2Dto {
    func toScanV2Result() -> PenguinLifeScanV2Result {
        PenguinLifeScanV2Result(goodsId: id, categoryCode: categoryCode, categoryName: categoryName)
    }
}

extension PenguinLifeShopOutlineDto {
    func toShopOutlineSnapshot() -> PenguinLifeShopOutlineSnapshot {
        PenguinLifeShopOutlineSnapshot(lat: lat, lng: lng)
    }
}

extension PenguinLifeWasherDevice {
    /// 由 details 快照构建状态条目；与主页 label 同源，不做二次请求。
    func toWasherStatusEntry() -> PenguinLifeWasherStatusEntry {
        let trimmedImei = imei?.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedCategoryCode = categoryCode.trimmingCharacters(in: .whitespacesAndNewlines)
        return PenguinLifeWasherStatusEntry(
            label: penguinLifeDeviceStatusLabel(deviceErrorCode),
            imei: trimmedImei?.isEmpty == false ? trimmedImei : nil,
            categoryCode: trimmedCategoryCode.isEmpty ? nil : trimmedCategoryCode,
            deviceErrorCode: deviceErrorCode
        )
    }
}