import Foundation

/// 喝水记录卡设备筛选偏好（跨启动记忆；nil 为「全部」）。
final class PenguinLifeWaterFilterStore {
    private let logger = FlashLogger(name: "PenguinLifeWaterFilterStore")
    private let preferences: FlashPreferences

    init(preferences: FlashPreferences) {
        self.preferences = preferences
    }

    /// 当前筛选设备 goodsId；无记录或空白为 nil（全部）。
    var filterGoodsId: String? {
        guard let raw = preferences.string(forKey: Self.key), raw.trimmedNonBlank != nil else {
            return nil
        }
        return raw
    }

    /// 记录筛选；nil 清除记录回到「全部」。
    func setFilterGoodsId(_ goodsId: String?) async {
        preferences.set(goodsId, forKey: Self.key)
        OperationTrace.subEvent(
            logger,
            "storage-write",
            "success",
            "water filter stored goodsId=\(goodsId ?? "nil")"
        )
    }

    private static let key = "water_stats_filter_goods_id"
}