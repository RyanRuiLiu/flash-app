package com.ryanliu.flash.penguinlife.washer

import com.ryanliu.flash.penguinlife.data.PenguinLifeWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/** [penguinLifeWasherCardState]：主页洗衣机卡状态。 */
class PenguinLifeWasherCardStateTest {
    @Test
    fun selfUse_showsRemainingTimeWithoutClick() {
        val now = 1_700_000_000_000L
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry(),
                runningOrder = runningOrder(completeTimeEpochMs = now + 12 * 60_000L),
                isLoggedIn = true,
                nowEpochMs = now,
            )

        assertEquals("12:00", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun otherUse_isNotClickable() {
        val state =
            penguinLifeWasherCardState(
                entry = inUseEntry(),
                runningOrder = null,
                isLoggedIn = true,
                nowEpochMs = 0L,
            )

        assertEquals("使用中", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun loggedOut_showsLoginPromptOnly() {
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry(),
                runningOrder = null,
                isLoggedIn = false,
                nowEpochMs = 0L,
            )

        assertEquals("未登录", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun idle_opensDevice() {
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry(),
                runningOrder = null,
                isLoggedIn = true,
                nowEpochMs = 0L,
            )

        assertEquals("空闲", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.OpenDevice, state.action)
    }

    @Test
    fun idleWithoutImei_promptsMessage() {
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry().copy(imei = ""),
                runningOrder = null,
                isLoggedIn = true,
                nowEpochMs = 0L,
            )

        assertEquals("空闲", state.valueText)
        assertEquals(
            PenguinLifeWasherCardAction.Message("无法获取设备编号"),
            state.action,
        )
    }

    @Test
    fun runningFault_showsFaultDescWithoutClick() {
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry(),
                runningOrder =
                    runningOrder(
                        completeTimeEpochMs = null,
                    ).copy(faultText = "门锁异常"),
                isLoggedIn = true,
                nowEpochMs = 0L,
            )

        assertEquals("门锁异常", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun runningFault_takesPrecedenceOverCountdown() {
        val now = 1_700_000_000_000L
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry(),
                runningOrder =
                    runningOrder(completeTimeEpochMs = now + 12 * 60_000L)
                        .copy(faultText = "门锁异常"),
                isLoggedIn = true,
                nowEpochMs = now,
            )

        // 故障优先：有剩余时间也不显示倒计时。
        assertEquals("门锁异常", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun nonWasherEntry_showsLabelWithoutClick() {
        val state =
            penguinLifeWasherCardState(
                entry = idleEntry().copy(categoryCode = "04"),
                runningOrder = null,
                isLoggedIn = true,
                nowEpochMs = 0L,
            )

        assertEquals("空闲", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun missingEntry_showsDashPlaceholder() {
        val state =
            penguinLifeWasherCardState(
                entry = null,
                runningOrder = null,
                isLoggedIn = true,
                nowEpochMs = 0L,
            )

        assertEquals("—", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun runningOrderWithoutEntry_showsRemainingTime() {
        val now = 1_700_000_000_000L
        val state =
            penguinLifeWasherCardState(
                entry = null,
                runningOrder = runningOrder(completeTimeEpochMs = now + 61_000L),
                isLoggedIn = true,
                nowEpochMs = now,
            )

        assertEquals("01:01", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    @Test
    fun runningOrderBlankFault_fallsBackToRemainingTime() {
        val now = 1_700_000_000_000L
        val state =
            penguinLifeWasherCardState(
                entry = null,
                runningOrder =
                    runningOrder(completeTimeEpochMs = now + 61_000L)
                        .copy(faultText = "  "),
                isLoggedIn = true,
                nowEpochMs = now,
            )

        assertEquals("01:01", state.valueText)
        assertEquals(PenguinLifeWasherCardAction.None, state.action)
    }

    private companion object {
        fun idleEntry(): PenguinLifeWasherStatusEntry =
            PenguinLifeWasherStatusEntry(
                label = "空闲",
                imei = "imei-1",
                categoryCode = "00",
                deviceErrorCode = null,
            )

        fun inUseEntry(): PenguinLifeWasherStatusEntry = idleEntry().copy(label = "使用中")

        fun runningOrder(completeTimeEpochMs: Long?): PenguinLifeWasherRunningOrder =
            PenguinLifeWasherRunningOrder(
                goodsId = "g1",
                orderNo = "0120",
                orderId = "0120",
                completeTimeEpochMs = completeTimeEpochMs,
                machineFunctionName = "标准洗",
                markMinutes = 30,
                payPrice = "3.00",
            )
    }
}
