package com.ryanliu.flash.penguinlife.data.washer

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `order/list` 项映射运行单回归：状态、goodsId 匹配与导航 id 兜底。 */
internal class PenguinLifeWasherOrderListTest {
    private fun listItem(
        id: String,
        orderStatus: Int,
        goodsId: String,
        orderNo: String = "",
    ): PenguinLifeWasherOrderListItem =
        jsonObjectToListItem(
            buildJsonObject {
                put("id", JsonPrimitive(id))
                put("orderStatus", JsonPrimitive(orderStatus))
                if (orderNo.isNotBlank()) {
                    put("orderNo", JsonPrimitive(orderNo))
                }
                put(
                    "tradeOrderItem",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("goodsId", JsonPrimitive(goodsId))
                            },
                        )
                    },
                )
            },
        )

    private fun jsonObjectToListItem(
        obj: kotlinx.serialization.json.JsonObject,
    ): PenguinLifeWasherOrderListItem =
        PenguinLifeWasherOrderListItem(
            fields =
                obj.entries.associate { (key, element) ->
                    key to (element as? JsonPrimitive)?.content
                },
            tradeOrderItems =
                (obj["tradeOrderItem"] as? kotlinx.serialization.json.JsonArray)
                    ?.mapNotNull { entry -> entry as? kotlinx.serialization.json.JsonObject }
                    ?.map { entry ->
                        entry.entries.associate { (key, element) ->
                            key to (element as? JsonPrimitive)?.content
                        }
                    }.orEmpty(),
        )

    private val goodsIds = setOf("1101169505")

    @Test
    fun runningOrder_mapsFields() {
        val running =
            listItem(id = "id-1", orderStatus = 2, goodsId = "1101169505", orderNo = "no-1")
                .toWasherRunningOrder(goodsIds)
        assertTrue(running != null)
        assertEquals("1101169505", running!!.goodsId)
        assertEquals("id-1", running.orderId)
        assertEquals("no-1", running.orderNo)
    }

    @Test
    fun runningOrder_nonRunningStatusReturnsNull() {
        assertNull(
            listItem(id = "id-1", orderStatus = 3, goodsId = "1101169505")
                .toWasherRunningOrder(goodsIds),
        )
    }

    @Test
    fun runningOrder_goodsIdMismatchReturnsNull() {
        assertNull(
            listItem(id = "id-1", orderStatus = 2, goodsId = "9999")
                .toWasherRunningOrder(goodsIds),
        )
    }

    @Test
    fun runningOrder_missingOrderIdReturnsNull() {
        // navigationId 兜底 id/orderId/orderNo：三项全缺的项被丢弃。
        val item =
            PenguinLifeWasherOrderListItem(fields = emptyMap(), tradeOrderItems = emptyList())
        assertNull(item.toWasherRunningOrder(goodsIds))
    }
}
