package com.ryanliu.flash.penguinlife.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 出水轮询判据、promotions 构造与开阀回执判定的回归测试。 */
internal class PenguinLifeWaterPollTest {
    private fun snapshot(
        status: Int? = null,
        workStatus: Int? = null,
        amount: String? = null,
        identify: String? = null,
    ): PenguinLifeWaterSyncSnapshot =
        PenguinLifeWaterSyncSnapshot(
            status = status,
            workStatus = workStatus,
            amount = amount,
            identify = identify,
        )

    @Test
    fun evaluate_nullData_continuesImmediately() {
        assertEquals(
            PenguinLifeWaterSyncPollDecision.ContinueImmediate,
            evaluateWaterSyncPoll(null),
        )
    }

    @Test
    fun evaluate_deviceFault() {
        assertEquals(
            PenguinLifeWaterSyncPollDecision.DeviceFault,
            evaluateWaterSyncPoll(snapshot(status = 6)),
        )
    }

    @Test
    fun evaluate_settleWithCharge_readyToSettle() {
        val decision =
            evaluateWaterSyncPoll(snapshot(status = 3, amount = "0.05", identify = "order-1"))
        assertEquals(PenguinLifeWaterSyncPollDecision.ReadyToSettle("order-1"), decision)
        assertEquals(
            PenguinLifeWaterSyncPollDecision.ReadyToSettle("order-2"),
            evaluateWaterSyncPoll(snapshot(status = 5, amount = "0.10", identify = " order-2 ")),
        )
    }

    @Test
    fun evaluate_settleWithoutCharge_usageEnded() {
        assertEquals(
            PenguinLifeWaterSyncPollDecision.UsageEnded,
            evaluateWaterSyncPoll(snapshot(status = 3, amount = "0", identify = "order-1")),
        )
        assertEquals(
            PenguinLifeWaterSyncPollDecision.UsageEnded,
            evaluateWaterSyncPoll(snapshot(status = 5, amount = null, identify = null)),
        )
    }

    @Test
    fun evaluate_otherStatus_continuesAfterDelay() {
        assertEquals(
            PenguinLifeWaterSyncPollDecision.ContinueAfterDelay,
            evaluateWaterSyncPoll(snapshot(status = 4)),
        )
        assertEquals(
            PenguinLifeWaterSyncPollDecision.ContinueAfterDelay,
            evaluateWaterSyncPoll(snapshot(status = null)),
        )
    }

    @Test
    fun promotions_pointsOnAndOff() {
        assertEquals(
            """[{"promotionType":"-6"},{"promotionType":"-7"},{"promotionType":"8"}]""",
            buildWaterUnlockPromotionsJson(usePointsInPromotions = true),
        )
        assertEquals(
            """[{"promotionType":"-6"},{"promotionType":"-7"},{"promotionType":"-8"}]""",
            buildWaterUnlockPromotionsJson(usePointsInPromotions = false),
        )
    }

    @Test
    fun msgSync_successByStateOrCode() {
        assertTrue(isMsgSyncSuccess(state = "ok", code = null))
        assertTrue(isMsgSyncSuccess(state = "OK", code = null))
        assertTrue(isMsgSyncSuccess(state = null, code = "05"))
        assertFalse(isMsgSyncSuccess(state = "fail", code = "06"))
        assertFalse(isMsgSyncSuccess(state = null, code = null))
    }
}
