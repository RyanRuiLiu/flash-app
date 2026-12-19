import Foundation

/// 设备控制偏好（积分抵扣开关），持久化于本地偏好存储。
final class PenguinLifeDevicePreferences {
    private let logger = FlashLogger(name: "PenguinLifeDevicePreferences")
    private let preferences: FlashPreferences

    init(preferences: FlashPreferences) {
        self.preferences = preferences
    }

    /// 开阀 promotions 是否使用积分抵扣；缺省关闭。
    var usePointsDiscount: Bool {
        preferences.bool(forKey: Self.key)
    }

    func setUsePointsDiscount(_ value: Bool) {
        preferences.set(value, forKey: Self.key)
        OperationTrace.subEvent(
            logger,
            "storage-write",
            "success",
            "points discount preference stored value=\(value)"
        )
    }

    private static let key = "device_use_points_discount"
}