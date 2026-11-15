package com.ryanliu.flash.penguinlife.data.washer

/** 洗衣机支付方式；`payType` 为 `pay/unify` 系列接口的支付类型值。 */
enum class PenguinLifeWasherPayMethod(
    val payType: String,
) {
    Alipay("13"),
    Balance("2"),
}

/**
 * 按实付金额与可用渠道选择支付方式：0 元单优先余额支付，其余优先支付宝。
 * 返回 null 表示没有可用渠道。
 */
internal fun resolveWasherPayMethod(
    payPrice: String?,
    channels: List<PenguinLifeWasherPayChannel>,
): PenguinLifeWasherPayMethod? {
    val isZeroPrice = payPrice?.toBigDecimalOrNull()?.signum() == 0
    if (isZeroPrice) {
        return channels
            .firstOrNull { channel -> channel.isUsableBalance() }
            ?.let { PenguinLifeWasherPayMethod.Balance }
            ?: channels
                .firstOrNull { channel -> channel.isUsableAlipay() }
                ?.let { PenguinLifeWasherPayMethod.Alipay }
    }
    return channels
        .firstOrNull { channel -> channel.isUsableAlipay() }
        ?.let { PenguinLifeWasherPayMethod.Alipay }
}

internal fun PenguinLifeWasherPayChannel.isUsableAlipay(): Boolean =
    method == ALIPAY_METHOD && useStatus

internal fun PenguinLifeWasherPayChannel.isUsableBalance(): Boolean =
    method == BALANCE_METHOD && useStatus

private const val ALIPAY_METHOD = 13
private const val BALANCE_METHOD = 2
