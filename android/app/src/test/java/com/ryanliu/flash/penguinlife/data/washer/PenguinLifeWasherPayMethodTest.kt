package com.ryanliu.flash.penguinlife.data.washer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 支付方式选择：0 元优先余额，其余优先支付宝。 */
internal class PenguinLifeWasherPayMethodTest {
    @Test
    fun zeroPrice_prefersBalance() {
        val method =
            resolveWasherPayMethod(
                payPrice = "0.00",
                channels =
                    listOf(
                        channel(method = BALANCE_METHOD),
                        channel(method = ALIPAY_METHOD),
                    ),
            )
        assertEquals(PenguinLifeWasherPayMethod.Balance, method)
    }

    @Test
    fun zeroPrice_withoutBalance_fallsBackToAlipay() {
        val method =
            resolveWasherPayMethod(
                payPrice = "0.00",
                channels = listOf(channel(method = ALIPAY_METHOD)),
            )
        assertEquals(PenguinLifeWasherPayMethod.Alipay, method)
    }

    @Test
    fun nonZeroPrice_usesAlipay() {
        val method =
            resolveWasherPayMethod(
                payPrice = "2.50",
                channels =
                    listOf(
                        channel(method = BALANCE_METHOD),
                        channel(method = ALIPAY_METHOD),
                    ),
            )
        assertEquals(PenguinLifeWasherPayMethod.Alipay, method)
    }

    @Test
    fun nonZeroPrice_withBalanceOnly_returnsNull() {
        assertNull(
            resolveWasherPayMethod(
                payPrice = "2.50",
                channels = listOf(channel(method = BALANCE_METHOD)),
            ),
        )
    }

    @Test
    fun unusableChannels_areIgnored() {
        assertNull(
            resolveWasherPayMethod(
                payPrice = "0.00",
                channels =
                    listOf(
                        channel(method = BALANCE_METHOD, useStatus = false),
                        channel(method = ALIPAY_METHOD, useStatus = false),
                    ),
            ),
        )
    }

    private fun channel(
        method: Int,
        useStatus: Boolean = true,
    ): PenguinLifeWasherPayChannel =
        PenguinLifeWasherPayChannel(
            method = method,
            methodName = null,
            defaultFlag = false,
            useStatus = useStatus,
            sort = null,
        )

    private companion object {
        const val ALIPAY_METHOD = 13
        const val BALANCE_METHOD = 2
    }
}
