package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherCombineItemDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherOrderDto
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 洗衣机映射解析回归测试：skuInfo 双形态 markMinutes 提取。 */
internal class PenguinLifeWasherMappingTest {
    @Test
    fun markMinutes_fromInlineObject() {
        val inline = buildJsonObject { put("markMinutes", 30) }
        assertEquals(30, inline.markMinutesFromSkuInfo())
    }

    @Test
    fun markMinutes_fromJsonString() {
        val asString = kotlinx.serialization.json.JsonPrimitive("""{"markMinutes":45}""")
        assertEquals(45, asString.markMinutesFromSkuInfo())
    }

    @Test
    fun markMinutes_missingOrMalformedReturnsNull() {
        assertNull(buildJsonObject { }.markMinutesFromSkuInfo())
        assertNull(
            kotlinx.serialization.json
                .JsonPrimitive("broken")
                .markMinutesFromSkuInfo(),
        )
        assertNull(null.markMinutesFromSkuInfo())
    }

    @Test
    fun orderSnapshot_completeTimeFallsBackToTradeOrderItem() {
        val snapshot =
            PenguinLifeWasherOrderDto(
                id = "id-1",
                orderNo = "no-1",
                orderStatus = 2,
                completeTime = " ",
                tradeOrderItem =
                    listOf(
                        PenguinLifeWasherCombineItemDto(
                            goodsCategory = "00",
                            compleTime = "2026-12-20 23:30:00",
                        ),
                    ),
            ).toOrderSnapshot()
        assertEquals("id-1", snapshot.orderId)
        assertEquals("no-1", snapshot.orderNo)
        assertEquals("2026-12-20 23:30:00", snapshot.completeTime)
    }
}
