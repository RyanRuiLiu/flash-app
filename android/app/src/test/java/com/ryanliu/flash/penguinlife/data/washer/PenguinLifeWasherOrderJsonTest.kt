package com.ryanliu.flash.penguinlife.data.washer

import java.math.BigDecimal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 洗衣机促销载荷组装回归测试：选中项映射、积分强制、排除条目附加、容错回落。
 */
internal class PenguinLifeWasherOrderJsonTest {
    private val previewPromotions = """
        [{"promotionType":7,"options":[{"promotionId":365405,"promotionType":7,
        "assetId":218877228,"oldPromotionId":"","orgId":0,"isAvailable":true,"isUsed":true}]},
        {"promotionType":8,"options":[{"promotionId":0,"promotionType":8,
        "assetId":0,"oldPromotionId":"","orgId":200103230,"isAvailable":true,"isUsed":false}]}]
    """

    @Test
    fun provisionalNetPrice_subtractsPointsDiscount() {
        val preview =
            PenguinLifeWasherPreview(
                tradeType = 1,
                originPrice = null,
                discountPrice = null,
                realPrice = "3.00",
                items = emptyList(),
                promotionsJson =
                    """[{"promotionType":8,"options":[{"promotionId":0,"promotionType":8,
                    "assetId":0,"oldPromotionId":"","orgId":200103230,
                    "isAvailable":true,"isUsed":false,
                    "promotionDetail":{"discountPrice":0.61}}]}]""",
            )
        assertEquals(BigDecimal("2.39"), washerProvisionalNetPrice(preview))
        assertNull(washerProvisionalNetPrice(preview.copy(realPrice = null)))
        assertEquals(
            BigDecimal("3.00"),
            washerProvisionalNetPrice(preview.copy(promotionsJson = null)),
        )
    }

    @Test
    fun reselect_carriesUsedAndAvailablePoints() {
        val entries =
            Json
                .parseToJsonElement(
                    buildWasherReselectedPromotionsJson(previewPromotions),
                ).jsonArray
        assertEquals(2, entries.size)
        val coupon = entries[0].jsonObject
        assertEquals("365405", coupon.getValue("promotionId").jsonPrimitive.content)
        assertEquals("7", coupon.getValue("promotionType").jsonPrimitive.content)
        assertEquals("218877228", coupon.getValue("assetId").jsonPrimitive.content)
        assertEquals("0", coupon.getValue("orgId").jsonPrimitive.content)
        val points = entries[1].jsonObject
        assertEquals("8", points.getValue("promotionType").jsonPrimitive.content)
        assertEquals("200103230", points.getValue("orgId").jsonPrimitive.content)
    }

    @Test
    fun create_carriesUsedPointsAndForbiddenEntry() {
        val entries =
            Json
                .parseToJsonElement(
                    buildWasherCreatePromotionsJson(previewPromotions, "200103230"),
                ).jsonArray
        // create 按选择规则携带：券（isUsed）+ 积分（type8 可用）+ type-4 排除条目。
        assertEquals(3, entries.size)
        assertEquals(
            "7",
            entries[0]
                .jsonObject
                .getValue("promotionType")
                .jsonPrimitive
                .content,
        )
        assertEquals(
            "8",
            entries[1]
                .jsonObject
                .getValue("promotionType")
                .jsonPrimitive
                .content,
        )
        val forbidden = entries[2].jsonObject
        assertEquals("4", forbidden.getValue("promotionType").jsonPrimitive.content)
        assertEquals("3482", forbidden.getValue("oldPromotionId").jsonPrimitive.content)
        assertEquals("200103230", forbidden.getValue("orgId").jsonPrimitive.content)
    }

    @Test
    fun create_blankPromotions_fallsBackToForbiddenOnly() {
        val entries =
            Json
                .parseToJsonElement(
                    buildWasherCreatePromotionsJson(null, "200103230"),
                ).jsonArray
        assertEquals(1, entries.size)
        assertEquals(
            "4",
            entries[0]
                .jsonObject
                .getValue("promotionType")
                .jsonPrimitive
                .content,
        )
    }

    @Test
    fun create_blankOrgId_omitsForbiddenEntry() {
        val entries =
            Json
                .parseToJsonElement(
                    buildWasherCreatePromotionsJson(previewPromotions, ""),
                ).jsonArray
        // orgId 缺失仅省略 type-4 排除条目；优惠项（券 + 积分）照常携带。
        assertEquals(2, entries.size)
        assertEquals(
            "7",
            entries[0]
                .jsonObject
                .getValue("promotionType")
                .jsonPrimitive
                .content,
        )
        assertEquals(
            "8",
            entries[1]
                .jsonObject
                .getValue("promotionType")
                .jsonPrimitive
                .content,
        )
    }
}
