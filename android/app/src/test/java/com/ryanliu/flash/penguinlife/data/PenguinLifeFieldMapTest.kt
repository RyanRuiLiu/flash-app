package com.ryanliu.flash.penguinlife.data

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 弱 schema 字段映射回归测试：null 与空串区分、嵌套对象原文保留。 */
internal class PenguinLifeFieldMapTest {
    @Test
    fun fieldMap_distinguishesNullAndEmpty() {
        val document =
            buildJsonObject {
                put("nullField", kotlinx.serialization.json.JsonNull)
                put("emptyField", kotlinx.serialization.json.JsonPrimitive(""))
                put("textField", kotlinx.serialization.json.JsonPrimitive("值"))
            }.toInspectDocument()
        assertNull(document.fieldMap.valueOf("nullField"))
        assertEquals("", document.fieldMap.valueOf("emptyField"))
        assertEquals("值", document.fieldMap.valueOf("textField"))
        assertNull(document.fieldMap.valueOf("absent"))
    }

    @Test
    fun fieldMap_nestedObjectKeepsRawText() {
        val nested =
            buildJsonObject {
                put("inner", kotlinx.serialization.json.JsonPrimitive(1))
            }
        val document =
            buildJsonObject {
                put("obj", nested)
            }.toInspectDocument()
        assertEquals("""{"inner":1}""", document.fieldMap.valueOf("obj"))
    }

    @Test
    fun inspectDocument_zeroOrNullSkuPriceMapping() {
        val document =
            buildJsonObject {
                put("deviceId", kotlinx.serialization.json.JsonPrimitive(0))
            }.toInspectDocument()
        // 数字原文转文本（"0"），不再与缺失混淆。
        assertEquals("0", document.fieldMap.valueOf("deviceId"))
    }
}
