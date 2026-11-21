package com.ryanliu.flash.penguinlife.data.washer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** 洗衣机下单 items 载荷回归测试：主 SKU 结构与附加商品份数。 */
internal class PenguinLifeWasherItemsJsonTest {
    private val device =
        PenguinLifeWasherDevice(
            goodsId = "1101169505",
            name = "南通大学4号机",
            categoryCode = "00",
            imei = "imei-1",
            orgId = "100",
            shopId = "shop-1",
            machineId = null,
            payment = "after",
            tradeMain = 1,
            payTypes = listOf(13),
            deviceErrorCode = null,
            deviceErrorMsg = null,
            announcementContent = null,
        )

    private val sku =
        PenguinLifeWasherSku(
            skuId = "9001",
            name = "标准洗",
            feature = null,
            price = "4.00",
            discountPrice = "3.00",
            vipDiscountPrice = null,
            unit = "40分钟",
            attach = 0,
            defaultModel = true,
            scanAvailable = true,
            stockState = null,
            extAttrJson = null,
        )

    private fun attachItem(
        skuId: String,
        copies: Int,
    ): PenguinLifeWasherAttachItem =
        PenguinLifeWasherAttachItem(
            goodsId = "1101169601",
            skuId = skuId,
            categoryCode = "1001",
            categoryName = "洗衣液",
            name = "洗衣液一份",
            price = "2.00",
            isDefault = false,
            copies = copies,
            description = null,
        )

    private fun session(
        selectedSkuId: String?,
        attachIds: Set<String>,
        attachItems: List<PenguinLifeWasherAttachItem>,
    ): PenguinLifeWasherSession =
        PenguinLifeWasherSession(
            goodsId = device.goodsId,
            deviceName = device.name.orEmpty(),
            imei = device.imei.orEmpty(),
            device = device,
            skus = listOf(sku),
            attachItems = attachItems,
            selectedSkuId = selectedSkuId,
            selectedAttachSkuIds = attachIds,
        )

    @Test
    fun items_mainSkuOnly() {
        val items =
            Json
                .parseToJsonElement(buildWasherItemsJson(session("9001", emptySet(), emptyList())))
                .jsonArray
        assertEquals(1, items.size)
        val item = items[0].jsonObject
        assertEquals("1", item.getValue("amount").jsonPrimitive.content)
        assertEquals("1101169505", item.getValue("goodsId").jsonPrimitive.content)
        assertEquals("1", item.getValue("num").jsonPrimitive.content)
        assertEquals("9001", item.getValue("skuId").jsonPrimitive.content)
        assertEquals("1", item.getValue("soldType").jsonPrimitive.content)
    }

    @Test
    fun items_mainSkuWithAttachCopies() {
        val attach = listOf(attachItem("9101", copies = 2))
        val items =
            Json
                .parseToJsonElement(
                    buildWasherItemsJson(session("9001", setOf("9101"), attach)),
                ).jsonArray
        assertEquals(2, items.size)
        assertEquals(
            "1101169601",
            items[1]
                .jsonObject
                .getValue("goodsId")
                .jsonPrimitive.content,
        )
        // 附加份数作为 amount，且不低于 1。
        assertEquals(
            "2",
            items[1]
                .jsonObject
                .getValue("amount")
                .jsonPrimitive.content,
        )
    }

    @Test
    fun items_noSelectionYieldsEmptyArray() {
        assertEquals("[]", buildWasherItemsJson(session(null, emptySet(), emptyList())))
    }
}
