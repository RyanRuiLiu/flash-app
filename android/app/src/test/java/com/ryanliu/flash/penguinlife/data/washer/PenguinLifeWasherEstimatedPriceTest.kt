package com.ryanliu.flash.penguinlife.data.washer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 本地估算应付金额回归：优惠价优先、附加累加、不可解析回落 null。 */
internal class PenguinLifeWasherEstimatedPriceTest {
    private fun sku(
        price: String?,
        discountPrice: String?,
    ): PenguinLifeWasherSku =
        PenguinLifeWasherSku(
            skuId = "9001",
            name = "标准洗",
            feature = null,
            price = price,
            discountPrice = discountPrice,
            vipDiscountPrice = null,
            unit = null,
            attach = 0,
            defaultModel = true,
            scanAvailable = true,
            stockState = null,
            extAttrJson = null,
        )

    private fun attach(price: String?): PenguinLifeWasherAttachItem =
        PenguinLifeWasherAttachItem(
            goodsId = "1101169601",
            skuId = "9101",
            categoryCode = "1001",
            categoryName = null,
            name = null,
            price = price,
            isDefault = false,
            copies = 1,
            description = null,
        )

    @Test
    fun estimated_prefersDiscountPrice() {
        assertEquals("3.00", penguinLifeWasherEstimatedPrice(sku("4.00", "3.00"), emptyList()))
    }

    @Test
    fun estimated_fallsBackToPrice() {
        assertEquals("4.00", penguinLifeWasherEstimatedPrice(sku("4.00", null), emptyList()))
    }

    @Test
    fun estimated_sumsAttachPrices() {
        val total =
            penguinLifeWasherEstimatedPrice(
                sku("3.00", "3.00"),
                listOf(attach("2.00"), attach("1.50")),
            )
        assertEquals("6.50", total)
    }

    @Test
    fun estimated_unparsableReturnsNull() {
        assertNull(penguinLifeWasherEstimatedPrice(sku("abc", null), emptyList()))
        assertNull(penguinLifeWasherEstimatedPrice(sku("3.00", "3.00"), listOf(attach("x"))))
        assertNull(penguinLifeWasherEstimatedPrice(null, emptyList()))
    }
}
