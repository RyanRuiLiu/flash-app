package com.ryanliu.flash.penguinlife.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 支付宝结果解析回归测试：9000 成功、6001 取消、其余失败携带 memo、null 响应。 */
internal class PenguinLifeAlipayGatewayTest {
    @Test
    fun parse_success9000() {
        assertEquals(
            PenguinLifeWasherPaymentResult.Success,
            parseAlipayMapResult(mapOf("resultStatus" to "9000")),
        )
    }

    @Test
    fun parse_cancelled6001() {
        assertEquals(
            PenguinLifeWasherPaymentResult.Cancelled,
            parseAlipayMapResult(mapOf("resultStatus" to "6001")),
        )
    }

    @Test
    fun parse_otherStatusFailedWithMemo() {
        val result =
            parseAlipayMapResult(
                mapOf("resultStatus" to "4000", "memo" to "支付失败"),
            )
        assertTrue(result is PenguinLifeWasherPaymentResult.Failed)
        assertEquals("支付失败", (result as PenguinLifeWasherPaymentResult.Failed).message)
    }

    @Test
    fun parse_failedBlankMemoKeepsNull() {
        val result =
            parseAlipayMapResult(
                mapOf("resultStatus" to "4000", "memo" to " "),
            )
        assertTrue(result is PenguinLifeWasherPaymentResult.Failed)
        assertNull((result as PenguinLifeWasherPaymentResult.Failed).message)
    }

    @Test
    fun parse_nullResultFailed() {
        val result = parseAlipayMapResult(null)
        assertTrue(result is PenguinLifeWasherPaymentResult.Failed)
        assertNull((result as PenguinLifeWasherPaymentResult.Failed).message)
    }

    @Test
    fun parse_processing8000FallsToFailed() {
        // 8000（可能已支付）：按失败处理回选程序页，续付链 payStatus 前查兜住不重复扣款。
        assertTrue(
            parseAlipayMapResult(mapOf("resultStatus" to "8000")) is
                PenguinLifeWasherPaymentResult.Failed,
        )
    }
}
