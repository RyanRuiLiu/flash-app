package com.ryanliu.flash.shower.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 水控板状态字节位义与结果文案回归测试。 */
internal class ShowerWaterBoardTest {
    @Test
    fun knownStatus_lowBitsOnly() {
        assertTrue(isKnownWaterStatus(null) == false)
        for (status in 0x00..0x07) {
            assertTrue(isKnownWaterStatus(status))
        }
        for (status in 0x08..0x80 step 0x08) {
            assertFalse(isKnownWaterStatus(status))
        }
    }

    @Test
    fun authorized_onlyLowAuthBit() {
        assertTrue(isWaterAuthorized(0x01))
        assertTrue(isWaterAuthorized(0x03))
        assertFalse(isWaterAuthorized(0x02))
        assertFalse(isWaterAuthorized(0x00))
        // 未读取与未定义位一律视为未授权。
        assertFalse(isWaterAuthorized(null))
        assertFalse(isWaterAuthorized(0x09))
    }

    @Test
    fun resultText_openByStatus() {
        // 授权位与按钮位同时置位：现场需先关按钮再按电磁阀。
        assertEquals(
            "已授权出水，请先关闭电磁阀再重新打开出水",
            waterActionResultText(ShowerWaterAction.OPEN, 0x03),
        )
        assertEquals(
            "已授权出水，打开电磁阀即可出水",
            waterActionResultText(ShowerWaterAction.OPEN, 0x01),
        )
        // 状态读不出（未读取/未定义位）按操作已受理给基础文案。
        assertEquals(
            "已授权出水，打开电磁阀即可出水",
            waterActionResultText(ShowerWaterAction.OPEN, null),
        )
        assertEquals(
            "已授权出水，打开电磁阀即可出水",
            waterActionResultText(ShowerWaterAction.OPEN, 0x08),
        )
    }

    @Test
    fun resultText_closeByStatus() {
        // 仅按钮位置位：电磁阀仍打开，再按一次即可关闭。
        assertEquals(
            "已断水，电磁阀仍打开，再按一次即可关闭",
            waterActionResultText(ShowerWaterAction.CLOSE, 0x02),
        )
        assertEquals("已断水", waterActionResultText(ShowerWaterAction.CLOSE, 0x00))
        assertEquals("已断水", waterActionResultText(ShowerWaterAction.CLOSE, null))
    }
}
