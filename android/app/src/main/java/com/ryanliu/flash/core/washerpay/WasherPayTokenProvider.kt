package com.ryanliu.flash.core.washerpay

/**
 * 洗衣机支付链会话 token 契约：截取模式开启时由星火侧提供池会话 token，
 * 关闭时洗衣机支付链沿用用户本人会话。消费方为洗衣机流程协调器。
 */
interface WasherPayTokenProvider {
    /** 星火截取开关是否开启。 */
    fun isInterceptionEnabled(): Boolean

    /**
     * 领取支付链会话 token：从星火常用设备中选择目标机并取得会话 token。
     * 目标机未绑定或绑定形态不可用（非 NQT/IMEI）时，以设备 IMEI 自动绑定
     * （星火绑定接口幂等：已绑条目为更新）。失败时 message 为可直接展示的
     * 用户文案（保证非空）。
     */
    suspend fun acquirePayToken(
        goodsId: String,
        imei: String?,
        orgId: String?,
        deviceName: String?,
    ): Result<String>
}
