package com.ryanliu.flash.penguinlife.data.washer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 倒计时文案回归测试：mm:ss 格式、到期归零、无完成时间返回 null。 */
internal class PenguinLifeWasherTimeTest {
    @Test
    fun remaining_formatsMmSs() {
        val now = 1_700_000_000_000L
        assertEquals("30:00", penguinLifeWasherRemainingText(now + 30 * 60_000L, now))
        assertEquals("01:05", penguinLifeWasherRemainingText(now + 65_000L, now))
        assertEquals("00:01", penguinLifeWasherRemainingText(now + 1_000L, now))
    }

    @Test
    fun remaining_expiredOrExcessiveCoerceToZero() {
        val now = 1_700_000_000_000L
        assertEquals("00:00", penguinLifeWasherRemainingText(now - 1L, now))
        assertEquals("00:00", penguinLifeWasherRemainingText(now, now))
    }

    @Test
    fun remaining_nullCompleteTimeReturnsNull() {
        assertNull(penguinLifeWasherRemainingText(null, 0L))
    }

    @Test
    fun parseCompleteTime_validAndInvalid() {
        val parsed = penguinLifeWasherParseCompleteTime("2026-11-21 08:00:00")
        assertTrue(parsed != null && parsed > 0L)
        assertNull(penguinLifeWasherParseCompleteTime("not-a-time"))
        assertNull(penguinLifeWasherParseCompleteTime(null))
    }
}
