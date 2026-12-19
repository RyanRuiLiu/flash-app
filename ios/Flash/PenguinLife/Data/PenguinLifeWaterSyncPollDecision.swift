import Foundation

/// 出水轮询单次判据。
enum PenguinLifeWaterSyncPollDecision: Equatable {
    /// `data == null`：立即再 sync。
    case continueImmediate
    /// 未到结算态：1.5s 后再 sync。
    case continueAfterDelay
    /// 结算态且无用量：提示「使用结束」→ 空闲。
    case usageEnded
    /// 结算态且有用量、identify 非空：进入后付结算。
    case readyToSettle(orderNo: String)
    /// `status == 6`：设备故障。
    case deviceFault
}

/// `machine/msg/sync` 的开阀成功判据：state=ok 或 code=05。
func isMsgSyncSuccess(state: String?, code: String?) -> Bool {
    (state ?? "").caseInsensitiveCompare(msgSyncOpenCode) == .orderedSame || code == "05"
}

private let msgSyncOpenCode = "ok"

/// unlock body `promotions` JSON；积分抵扣开=第三项 `8`，关=`-8`。
func buildWaterUnlockPromotionsJson(usePointsInPromotions: Bool) -> String {
    let thirdType = usePointsInPromotions ? "8" : "-8"
    return "[{\"promotionType\":\"-6\"},{\"promotionType\":\"-7\"},{\"promotionType\":\"\(thirdType)\"}]"
}

extension PenguinLifeWaterSyncSnapshot {
    /// 结算态且有用量、identify 非空白。
    var isSettleWithCharge: Bool {
        guard let status else { return false }
        let amountPositive = (Double(amount ?? "") ?? 0.0) > 0.0
        let hasIdentify = (identify ?? "").trimmedNonBlank != nil
        return (status == 3 || status == 5) && amountPositive && hasIdentify
    }
}

/// 单次 `water/sync` 快照 → 判据。
func evaluateWaterSyncPoll(_ snapshot: PenguinLifeWaterSyncSnapshot?) -> PenguinLifeWaterSyncPollDecision {
    guard let snapshot else { return .continueImmediate }
    if snapshot.status == 6 {
        return .deviceFault
    }
    if snapshot.isSettleWithCharge {
        return .readyToSettle(orderNo: (snapshot.identify ?? "").trimmingCharacters(in: .whitespacesAndNewlines))
    }
    if snapshot.status == 3 || snapshot.status == 5 {
        return .usageEnded
    }
    return .continueAfterDelay
}