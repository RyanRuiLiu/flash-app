package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 弱 schema 可空字符串解码回归：数字/布尔原文转文本，null 保持 null。 */
internal class PenguinLifeFlexibleStringSerializerTest {
    @Test
    fun decode_primitivesToText() {
        assertEquals("0.05", decode(JsonPrimitive(0.05)))
        assertEquals("true", decode(JsonPrimitive(true)))
        assertEquals("raw", decode(JsonPrimitive("raw")))
    }

    @Test
    fun decode_nullAndObject() {
        assertNull(decode(JsonNull))
        assertEquals(
            """{"a":1}""",
            decode(buildJsonObject { put("a", kotlinx.serialization.json.JsonPrimitive(1)) }),
        )
    }

    private fun decode(element: kotlinx.serialization.json.JsonElement): String? =
        Json.decodeFromJsonElement(PenguinLifeFlexibleNullableStringSerializer, element)
}
