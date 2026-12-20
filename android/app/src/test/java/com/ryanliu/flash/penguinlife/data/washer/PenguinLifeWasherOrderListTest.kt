package com.ryanliu.flash.penguinlife.data.washer

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `order/list` 项映射运行单回归：状态、账号维度商品识别与导航 id 兜底。 */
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
    ): PenguinLifeWasherOrderListItem = requireNotNull(obj.toWasherOrderListItem())

    @Test
    fun runningOrder_mapsFields() {
        val running =
            listItem(id = "id-1", orderStatus = 2, goodsId = "1101169505", orderNo = "no-1")
                .toWasherRunningOrder()
        assertTrue(running != null)
        assertEquals("1101169505", running!!.goodsId)
        assertEquals("id-1", running.orderId)
        assertEquals("no-1", running.orderNo)
    }

    @Test
    fun runningOrder_nonRunningStatusReturnsNull() {
        assertNull(
            listItem(id = "id-1", orderStatus = 3, goodsId = "1101169505")
                .toWasherRunningOrder(),
        )
    }

    @Test
    fun runningOrder_unknownGoodsIdStillMaps() {
        // 账号维度外部支付订单可能落在本地未登记的机台，列表映射不得按本地设备清单过滤。
        val running =
            listItem(id = "id-1", orderStatus = 2, goodsId = "9999")
                .toWasherRunningOrder()
        assertNotNull(running)
        assertEquals("9999", running?.goodsId)
    }

    @Test
    fun runningOrder_missingOrderIdReturnsNull() {
        // navigationId 兜底 id/orderId/orderNo：三项全缺的项被丢弃。
        val item =
            PenguinLifeWasherOrderListItem(fields = emptyMap(), tradeOrderItems = emptyList())
        assertNull(item.toWasherRunningOrder())
    }

    @Test
    fun runningOrder_combinedOrderPrefersWasherCategoryItem() {
        // 组合单附加商品项可能排在洗衣机项之前，必须按 goodsCategory=00 选定洗衣机商品与完成时间。
        val item =
            jsonObjectToListItem(
                buildJsonObject {
                    put("id", JsonPrimitive("id-combined"))
                    put("orderStatus", JsonPrimitive(2))
                    put(
                        "tradeOrderItem",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("goodsId", JsonPrimitive("addon-1"))
                                    put("goodsCategory", JsonPrimitive("04"))
                                    put("compleTime", JsonPrimitive("2026-12-20 22:00:00"))
                                },
                            )
                            add(
                                buildJsonObject {
                                    put("goodsId", JsonPrimitive("1101169505"))
                                    put("goodsCategory", JsonPrimitive("00"))
                                    put("compleTime", JsonPrimitive("2026-12-20 23:30:00"))
                                },
                            )
                        },
                    )
                },
            )
        val running = item.toWasherRunningOrder()
        assertEquals("1101169505", running?.goodsId)
        assertEquals(
            penguinLifeWasherParseCompleteTime("2026-12-20 23:30:00"),
            running?.completeTimeEpochMs,
        )
    }

    @Test
    fun runningOrder_combinedOrderWithoutCategoryPrefersRegisteredDevice() {
        val item =
            jsonObjectToListItem(
                buildJsonObject {
                    put("id", JsonPrimitive("id-combined-no-category"))
                    put("orderStatus", JsonPrimitive(2))
                    put(
                        "tradeOrderItem",
                        buildJsonArray {
                            add(buildJsonObject { put("goodsId", JsonPrimitive("addon-1")) })
                            add(buildJsonObject { put("goodsId", JsonPrimitive("1101169505")) })
                        },
                    )
                },
            )
        val running = item.toWasherRunningOrder(preferredGoodsIds = setOf("1101169505"))
        assertEquals("1101169505", running?.goodsId)
    }

    @Test
    fun navigationId_jsonNullFallsBackToOrderId() {
        // JSON null 不得转成 "null" 文本，否则 order/detail 会查错订单。
        val item =
            jsonObjectToListItem(
                buildJsonObject {
                    put("id", JsonNull)
                    put("orderId", JsonPrimitive("9001"))
                },
            )
        assertEquals("9001", item.navigationId())
    }

    @Test
    fun runningOrder_parsesTopLevelCompleteTime() {
        val item =
            jsonObjectToListItem(
                buildJsonObject {
                    put("id", JsonPrimitive("id-1"))
                    put("orderStatus", JsonPrimitive(2))
                    put("completeTime", JsonPrimitive("2026-12-20 23:30:00"))
                    put(
                        "tradeOrderItem",
                        buildJsonArray {
                            add(buildJsonObject { put("goodsId", JsonPrimitive("1101169505")) })
                        },
                    )
                },
            )
        val running = item.toWasherRunningOrder()
        assertNotNull(running?.completeTimeEpochMs)
    }

    @Test
    fun runningOrder_parsesNestedCompleTimeFallback() {
        val item =
            jsonObjectToListItem(
                buildJsonObject {
                    put("id", JsonPrimitive("id-1"))
                    put("orderStatus", JsonPrimitive(2))
                    put(
                        "tradeOrderItem",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("goodsId", JsonPrimitive("1101169505"))
                                    put("compleTime", JsonPrimitive("2026-12-20 23:30:00"))
                                },
                            )
                        },
                    )
                },
            )
        val running = item.toWasherRunningOrder()
        assertNotNull(running?.completeTimeEpochMs)
    }
}
