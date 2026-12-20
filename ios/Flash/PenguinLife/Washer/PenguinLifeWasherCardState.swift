import Foundation

/// 主页洗衣机卡片的文案与动作。
struct PenguinLifeWasherCardState: Equatable {
    let valueText: String
    let action: PenguinLifeWasherCardAction
}

/// 主页洗衣机卡片动作。
enum PenguinLifeWasherCardAction: Equatable {
    case none
    case openDevice
    case message(String)
}

/// 洗衣机卡片状态纯函数。
///
/// - Parameters:
///   - entry: 设备状态条目；details 未完成或失败时为 nil。
///   - runningOrder: 服务端查到的当前用户运行中订单。
///   - isLoggedIn: 胖乖生活登录态。
///   - nowEpochMs: 当前时间，用于剩余倒计时。
func penguinLifeWasherCardState(
    entry: PenguinLifeWasherStatusEntry?,
    runningOrder: PenguinLifeWasherRunningOrder?,
    isLoggedIn: Bool,
    nowEpochMs: Int64
) -> PenguinLifeWasherCardState {
    if let entry, !entry.isWasherCategory {
        return PenguinLifeWasherCardState(valueText: entry.label, action: .none)
    }
    if !isLoggedIn {
        return PenguinLifeWasherCardState(valueText: "未登录", action: .none)
    }
    // 运行中订单是账号维度的权威状态：设备短状态缺失（含未在本地登记的外部订单机台）仍展示倒计时。
    if let runningOrder {
        return washerCardRunningState(runningOrder, nowEpochMs: nowEpochMs)
    }
    guard let entry else {
        // 设备状态加载失败且无运行单：数值槽回落「—」占位。
        return PenguinLifeWasherCardState(valueText: "—", action: .none)
    }
    return washerCardIdleState(entry)
}

private func washerCardRunningState(
    _ runningOrder: PenguinLifeWasherRunningOrder,
    nowEpochMs: Int64
) -> PenguinLifeWasherCardState {
    if let faultText = runningOrder.faultText?.trimmedNonBlank {
        return PenguinLifeWasherCardState(valueText: faultText, action: .none)
    }
    if let remaining = penguinLifeWasherRemainingText(
        completeTimeEpochMs: runningOrder.completeTimeEpochMs,
        nowEpochMs: nowEpochMs
    ) {
        return PenguinLifeWasherCardState(valueText: remaining, action: .none)
    }
    return PenguinLifeWasherCardState(valueText: penguinLifeLabelInUse, action: .none)
}

private func washerCardIdleState(_ entry: PenguinLifeWasherStatusEntry) -> PenguinLifeWasherCardState {
    if entry.label == penguinLifeLabelIdle {
        let imeiBlank = (entry.imei ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if imeiBlank {
            return PenguinLifeWasherCardState(
                valueText: penguinLifeLabelIdle,
                action: .message(PenguinLifeWasherSessionCopy.missingImei)
            )
        }
        return PenguinLifeWasherCardState(valueText: penguinLifeLabelIdle, action: .openDevice)
    }
    return PenguinLifeWasherCardState(valueText: entry.label, action: .none)
}