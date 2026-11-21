package com.ryanliu.flash.penguinlife.data.washer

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
}
