package com.ryanliu.flash.penguinlife.data

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 饮水统计聚合回归测试：今昨分组、多单累加、金额求和、无效剔除。
 */
internal class PenguinLifeWaterStatsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val boundaries = PenguinLifeWaterDayBoundaries(zone)

    @Test
    fun boundaries_todayStartIsMidnight() {
        assertEquals(0, boundaries.todayStart.hour)
        assertEquals(0, boundaries.todayStart.minute)
        assertEquals(0, boundaries.yesterdayStart.hour)
    }

    @Test
    fun aggregate_splitsTodayAndYesterday() {
        val orders =
            listOf(
                orderAt(boundaries.todayStart.plusHours(8), 300, "0.00"),
                orderAt(boundaries.yesterdayStart.plusHours(10), 200, "0.00"),
            )
        val stats = aggregateWaterStats(orders, boundaries)
        assertEquals(1, stats.today.orderCount)
        assertEquals(300L, stats.today.volumeMl)
        assertEquals(1, stats.yesterday.orderCount)
        assertEquals(200L, stats.yesterday.volumeMl)
    }

    @Test
    fun aggregate_sumsMultipleOrdersPerDay() {
        val orders =
            listOf(
                orderAt(boundaries.todayStart.plusHours(1), 200, "0.50"),
                orderAt(boundaries.todayStart.plusHours(2), 100, "0.30"),
            )
        val stats = aggregateWaterStats(orders, boundaries)
        assertEquals(2, stats.today.orderCount)
        assertEquals(300L, stats.today.volumeMl)
        assertEquals(0, stats.today.amountYuan.compareTo(java.math.BigDecimal("0.80")))
    }

    @Test
    fun aggregate_ignoresOrdersOutsideWindow() {
        val orders =
            listOf(
                orderAt(boundaries.yesterdayStart.minusHours(1), 500, "1.00"),
                orderAt(boundaries.tomorrowStart, 500, "1.00"),
            )
        val stats = aggregateWaterStats(orders, boundaries)
        assertEquals(0, stats.today.orderCount)
        assertEquals(0, stats.yesterday.orderCount)
    }

    @Test
    fun parseWaterCreateTime_validFormat() {
        val time = parseWaterCreateTime("2026-11-14 09:30:00")
        assertEquals(9, time?.hour)
        assertEquals(30, time?.minute)
    }

    @Test
    fun parseWaterCreateTime_invalidReturnsNull() {
        assertNull(parseWaterCreateTime("not-a-time"))
        assertNull(parseWaterCreateTime(null))
    }

    @Test
    fun formatWaterVolumeLiter_twoDecimals() {
        assertEquals("0.30L", formatWaterVolumeLiter(300))
        assertEquals("1.00L", formatWaterVolumeLiter(1000))
    }

    @Test
    fun formatTokenCoinFen_yuanTwoDecimals() {
        assertEquals("12.34", formatTokenCoinFen(1234))
        assertEquals("0.00", formatTokenCoinFen(0))
        assertEquals("-12.34", formatTokenCoinFen(-1234))
    }

    private fun orderAt(
        time: java.time.LocalDateTime,
        volumeMl: Long,
        amountYuan: String,
    ): PenguinLifeWaterIncludedOrder =
        PenguinLifeWaterIncludedOrder(
            createTime = time,
            volumeMl = volumeMl,
            amountYuan = java.math.BigDecimal(amountYuan),
        )
}
