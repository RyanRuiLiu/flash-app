import Foundation

/// 洗衣机支付链会话 token 契约：截取模式开启时由星火侧提供池会话 token，
/// 关闭时洗衣机支付链沿用用户本人会话。消费方为洗衣机流程协调器。
protocol WasherPayTokenProvider {
    /// 星火截取开关是否开启。
    func isInterceptionEnabled() -> Bool

    /// 准备会话源：解析目标机绑定条目，之后可串行领取多个池会话 token。
    /// 失败时错误描述为可直接展示的用户文案。
    func prepareTokenSource(
        goodsId: String,
        imei: String?,
        orgId: String?,
        deviceName: String?
    ) async -> Result<WasherPayTokenSource, Error>
}

/// 星火池会话源：条目解析一次，可串行领取多个账号 token。
protocol WasherPayTokenSource {
    /// 领取下一个池会话 token；登录态失效时重登一次后重试。
    func acquireToken() async -> Result<String, Error>
}

