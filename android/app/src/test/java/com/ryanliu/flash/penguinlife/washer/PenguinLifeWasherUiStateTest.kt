package com.ryanliu.flash.penguinlife.washer

import com.ryanliu.flash.penguinlife.data.washer.FakeCatalog
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderSnapshot
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreview
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSession
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCopy
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 选程序页状态映射回归测试：主按钮推导、busy 标签、失败与运行反馈。 */
internal class PenguinLifeWasherUiStateTest {
    private val session =
        PenguinLifeWasherSession(
            goodsId = FakeCatalog.GOODS_ID,
            deviceName = FakeCatalog.fakeDevice().name.orEmpty(),
            imei = FakeCatalog.fakeDevice().imei.orEmpty(),
            device =
                FakeCatalog.fakeDevice().copy(announcementContent = "维护中"),
            skus = emptyList(),
            attachItems = emptyList(),
            preview =
                PenguinLifeWasherPreview(
                    tradeType = 1,
                    originPrice = null,
                    discountPrice = null,
                    realPrice = "3.00",
                    items = emptyList(),
                    promotionsJson = null,
                ),
        )

    @Test
    fun primaryAction_selectingShowsPrice() {
        val uiState =
            PenguinLifeWasherSessionState
                .SelectingSku(session.copy(selectedSkuId = "9001"))
                .toWasherUiState()
        val action = penguinLifeWasherPrimaryAction(uiState)
        assertEquals("确认下单 · ¥3.00", action.label)
        assertTrue(action.enabled)
        assertEquals(PenguinLifeWasherAction.Confirm, action.action)
        // 公告随 details 贯穿映射，供设备区展示。
        assertEquals("维护中", uiState.announcement)
    }

    @Test
    fun primaryAction_comparingShowsProgressAndKeepsClickable() {
        val uiState =
            PenguinLifeWasherSessionState
                .SelectingSku(
                    session = session.copy(selectedSkuId = "9001"),
                    compareRunning = true,
                    compareIndex = 3,
                    compareTotal = 10,
                ).toWasherUiState()
        val action = penguinLifeWasherPrimaryAction(uiState)
        assertEquals("比价中（3/10）· ¥3.00", action.label)
        assertTrue(action.enabled)
        assertEquals(PenguinLifeWasherAction.Confirm, action.action)
    }

    @Test
    fun primaryAction_creatingOrderShowsBusyLabel() {
        val uiState =
            PenguinLifeWasherSessionState.CreatingOrder(session).toWasherUiState()
        assertEquals("创建订单中…", uiState.busyLabel)
        val action = penguinLifeWasherPrimaryAction(uiState)
        assertTrue(!action.enabled)
        assertNull(action.action)
    }

    @Test
    fun primaryAction_runningAndFailedHideButton() {
        val running = PenguinLifeWasherSessionState.Running(session, null).toWasherUiState()
        assertNull(penguinLifeWasherPrimaryAction(running).label)
        val failed =
            PenguinLifeWasherSessionState
                .Failed(
                    session = null,
                    message = "失败",
                ).toWasherUiState()
        assertNull(penguinLifeWasherPrimaryAction(failed).label)
    }

    @Test
    fun feedback_runningFallsBackToStartedMessage() {
        val state = PenguinLifeWasherSessionState.Running(session, order = null, message = null)
        assertEquals(
            PenguinLifeWasherSessionCopy.WASHER_STARTED,
            state.penguinLifeWasherFeedback(),
        )
    }

    @Test
    fun feedback_completedReportsDone() {
        val state =
            PenguinLifeWasherSessionState.Completed(
                session,
                PenguinLifeWasherOrderSnapshot(
                    orderNo = "o",
                    orderId = "o",
                    orderType = null,
                    orderStatus = 3,
                    completeTime = null,
                    machineFunctionName = null,
                    markMinutes = null,
                    payPrice = null,
                    itemCategories = emptyList(),
                ),
            )
        assertEquals(PenguinLifeWasherSessionCopy.WASHER_DONE, state.penguinLifeWasherFeedback())
    }

    @Test
    fun failed_withoutDeviceShowsPageMessage() {
        val uiState =
            PenguinLifeWasherSessionState
                .Failed(session = null, message = "设备信息加载失败")
                .toWasherUiState()
        assertEquals("设备信息加载失败", uiState.errorMessage)
        // 有设备内容的失败：错误进 Toast 反馈而非页面。
        val withDevice =
            PenguinLifeWasherSessionState
                .Failed(session = session, message = "支付失败")
                .toWasherUiState()
        assertNull(withDevice.errorMessage)
    }
}
