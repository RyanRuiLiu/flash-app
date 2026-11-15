package com.ryanliu.flash.penguinlife.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 开阀分路、后付身份校验与软占用拦截的回归测试。 */
internal class PenguinLifeDispenseAdmissionTest {
    private fun detail(
        deviceErrorCode: String? = null,
        deviceErrorMsg: String? = null,
        payment: String? = "after",
        orgId: String? = "100",
        imei: String? = "imei-1",
        shopId: String? = "shop-1",
        categoryCode: String? = "04",
    ): PenguinLifeGoodsDetailSnapshot =
        PenguinLifeGoodsDetailSnapshot(
            goodsId = "1",
            name = "设备",
            imei = imei,
            orgId = orgId,
            shopId = shopId,
            deviceErrorCode = deviceErrorCode,
            deviceErrorMsg = deviceErrorMsg,
            categoryCode = categoryCode,
            payment = payment,
            supportAppUserFinish = true,
            flowmeter = null,
        )

    @Test
    fun route_emptyOrZeroCode_available() {
        assertTrue(
            detail(
                deviceErrorCode = null,
            ).resolveGoodsRoute() is PenguinLifeDeviceGoodsRoute.Available,
        )
        assertTrue(
            detail(
                deviceErrorCode = "0",
            ).resolveGoodsRoute() is PenguinLifeDeviceGoodsRoute.Available,
        )
    }

    @Test
    fun route_softInUse_available() {
        assertTrue(
            detail(
                deviceErrorCode = "2",
            ).resolveGoodsRoute() is PenguinLifeDeviceGoodsRoute.Available,
        )
        assertTrue(
            detail(
                deviceErrorCode = "4109",
            ).resolveGoodsRoute() is PenguinLifeDeviceGoodsRoute.Available,
        )
    }

    @Test
    fun route_hardCode_blockedWithServerMessage() {
        val route =
            detail(deviceErrorCode = "4204", deviceErrorMsg = "服务端原文").resolveGoodsRoute()
        assertEquals(
            PenguinLifeDeviceGoodsRoute.BlockedTip("服务端原文"),
            route,
        )
    }

    @Test
    fun route_hardCode_blockedWithCodeMessage() {
        val route = detail(deviceErrorCode = "4204").resolveGoodsRoute()
        assertEquals(
            PenguinLifeDeviceGoodsRoute.BlockedTip(
                "设备离线，请检查设备是否通电（若刚通电需要等待约3分钟设备才可联网完成）",
            ),
            route,
        )
    }

    @Test
    fun softInUseMessage_onlyForSoftCodes() {
        assertEquals("设备工作中，请更换设备使用", detail(deviceErrorCode = "2").softInUseMessage())
        assertNull(detail(deviceErrorCode = null).softInUseMessage())
        assertNull(detail(deviceErrorCode = "4204").softInUseMessage())
    }

    @Test
    fun validate_pass() {
        val identity = validateAfterPaymentIdentity(detail())
        assertTrue(identity.isSuccess)
        assertEquals(
            PenguinLifeWaterAdmissionIdentity(orgId = 100L, imei = "imei-1", shopId = "shop-1"),
            identity.getOrNull(),
        )
    }

    @Test
    fun validate_failures() {
        val cases =
            listOf(
                detail(payment = "pre") to "该设备不支持后付开阀",
                detail(orgId = null) to "无法获取店铺信息，暂不能开阀",
                detail(imei = "") to "无法获取设备编号，暂不能开阀",
                detail(shopId = null) to "无法获取店铺编号，暂不能开阀",
            )
        cases.forEach { (snapshot, message) ->
            val result = validateAfterPaymentIdentity(snapshot)
            assertEquals(message, result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun blockFresh_softInUse_blocked() {
        val result =
            blockFreshIfSoftInUse(
                detail(deviceErrorCode = "2"),
                PenguinLifeWaterAdmissionMode.Fresh,
            )
        assertEquals("设备工作中，请更换设备使用", result.exceptionOrNull()?.message)
    }

    @Test
    fun blockFresh_cleanOrResume_pass() {
        assertTrue(
            blockFreshIfSoftInUse(detail(), PenguinLifeWaterAdmissionMode.Fresh).isSuccess,
        )
        assertTrue(
            blockFreshIfSoftInUse(
                detail(deviceErrorCode = "2"),
                PenguinLifeWaterAdmissionMode.Resume,
            ).isSuccess,
        )
    }

    @Test
    fun userMessage_serverMessageFirst() {
        assertEquals(
            "原文",
            penguinLifeDeviceGoodsUserMessage(deviceErrorCode = "4204", deviceErrorMsg = "原文"),
        )
        assertEquals(
            "设备连接超时，请重试",
            penguinLifeDeviceGoodsUserMessage(deviceErrorCode = "-100", deviceErrorMsg = null),
        )
        assertEquals(
            "设备故障，请更换设备使用",
            penguinLifeDeviceGoodsUserMessage(deviceErrorCode = "9999", deviceErrorMsg = null),
        )
    }

    @Test
    fun extAttr_parsers() {
        val json = """{"flowmeter":1,"level":[{"price":"0.05"}]}"""
        assertEquals(1, json.parseGoodsDetailFlowmeter())
        assertEquals("0.05", json.parseSkuBillingRate())
        assertNull("{}".parseGoodsDetailFlowmeter())
        assertNull("{}".parseSkuBillingRate())
        assertNull(null.parseSkuBillingRate())
    }
}
