package com.ryanliu.flash.penguinlife.payment

import android.app.Activity

/** 洗衣机支付网关；生产为支付宝实现，测试替换为假实现。 */
internal interface PenguinLifeWasherPaymentGateway {
    suspend fun pay(
        activity: Activity?,
        orderInfo: String,
    ): PenguinLifeWasherPaymentResult
}

/** 支付结果；`Cancelled` 必须保留订单并允许再次支付。 */
internal sealed interface PenguinLifeWasherPaymentResult {
    data object Success : PenguinLifeWasherPaymentResult

    data object Cancelled : PenguinLifeWasherPaymentResult

    data class Failed(
        val message: String?,
    ) : PenguinLifeWasherPaymentResult
}
