import Foundation

/// 开阀前分路（details 设备码与主页 Toast 共用）。
enum PenguinLifeDeviceGoodsRoute: Equatable {
    /// 设备码为空 / `0`；可进入解锁。
    case available
    /// 远端硬不可用（离线/停用/故障等）；展示 `message`。
    case blockedTip(message: String)
}

extension PenguinLifeGoodsDetailSnapshot {
    /// `deviceErrorCode` 空 / `0` 视为可开阀。
    var isDeviceAvailable: Bool {
        let normalized = (deviceErrorCode ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return normalized.isEmpty || normalized == "0"
    }

    /// details「使用中」软码：可能他人在用，也可能是自己未结束的会话，由 water/sync 区分。
    var isSoftDeviceInUse: Bool {
        let normalized = (deviceErrorCode ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return normalized == "2" || normalized == "4109"
    }

    /// 是否饮水机（严格：`categoryCode == 04`）。
    var isWaterDispenser: Bool {
        categoryCode == PenguinLifeApiConfig.categoryCodeWaterDispenser
    }

    /// details 快照 → 开阀分路（软占用「使用中」不拦截，由 water/sync workStatus 区分自用/他用）。
    var goodsRoute: PenguinLifeDeviceGoodsRoute {
        if isDeviceAvailable || isSoftDeviceInUse {
            return .available
        }
        return .blockedTip(
            message: penguinLifeDeviceGoodsUserMessage(
                deviceErrorCode: deviceErrorCode,
                deviceErrorMsg: deviceErrorMsg
            )
        )
    }

    /// 软占用文案；仅在 Fresh 开阀且非 Resume 时使用。
    var softInUseMessage: String? {
        guard isSoftDeviceInUse else { return nil }
        return penguinLifeDeviceGoodsUserMessage(
            deviceErrorCode: deviceErrorCode,
            deviceErrorMsg: deviceErrorMsg
        )
    }
}