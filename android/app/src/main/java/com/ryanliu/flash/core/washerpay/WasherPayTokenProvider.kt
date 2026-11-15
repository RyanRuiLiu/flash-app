package com.ryanliu.flash.core.washerpay

/**
 * 洗衣机支付链会话 token 契约：截取模式开启时由星火侧提供池会话 token，
 * 关闭时洗衣机支付链沿用用户本人会话。消费方为洗衣机流程协调器。
 */
interface WasherPayTokenProvider {
    /** 星火截取开关是否开启。 */
    fun isInterceptionEnabled(): Boolean

    /**
     * 领取支付链会话 token：唤醒绑定设备取得池会话（目标机未绑定时自动绑定）
     * → 按目标设备与所选服务测算最优卡券 → 换发会话。会话 token 与设备无绑定
     * 关系（实测跨机下单成功）。失败时 message 为可直接展示的用户文案（保证非空）。
     */
    suspend fun acquirePayToken(
        goodsId: String,
        shopId: String,
        skuId: String,
        skuPrice: String,
        deviceName: String,
    ): Result<String>
}
