package com.ryanliu.flash.penguinlife.data

import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 单日饮水统计：次数、饮水量（ml）、金额（元）。 */
internal data class PenguinLifeWaterDayStats(
    val orderCount: Int = 0,
    val volumeMl: Long = 0L,
    val amountYuan: BigDecimal = BigDecimal.ZERO,
) {
    companion object {
        val EMPTY = PenguinLifeWaterDayStats()
    }
}

/** 今日与昨日饮水统计。 */
internal data class PenguinLifeWaterHomeStats(
    val today: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats.EMPTY,
    val yesterday: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats.EMPTY,
)

/** 计入统计的饮水订单。 */
internal data class PenguinLifeWaterIncludedOrder(
    val createTime: LocalDateTime,
    val volumeMl: Long,
    val amountYuan: BigDecimal,
    val machineName: String? = null,
)

/** 今/昨日窗口边界（系统时区）。 */
internal class PenguinLifeWaterDayBoundaries(
    zoneId: ZoneId,
) {
    val todayStart: LocalDateTime = LocalDateTime.now(zoneId).toLocalDate().atStartOfDay()
    val yesterdayStart: LocalDateTime = todayStart.minusDays(1)
    val tomorrowStart: LocalDateTime = todayStart.plusDays(1)
}

private val CREATE_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        "yyyy-MM-dd HH:mm:ss",
    )

/** 解析订单 createTime（`yyyy-MM-dd HH:mm:ss`）；格式不合法返回 null。 */
internal fun parseWaterCreateTime(raw: String?): LocalDateTime? =
    raw?.let {
        runCatching { LocalDateTime.parse(it, CREATE_TIME_FORMAT) }.getOrNull()
    }

/**
 * 按今/昨窗口聚合订单：逐日累加次数、饮水量与金额。
 * 窗口外订单不计入。
 */
internal fun aggregateWaterStats(
    orders: List<PenguinLifeWaterIncludedOrder>,
    boundaries: PenguinLifeWaterDayBoundaries,
): PenguinLifeWaterHomeStats {
    var todayCount = 0
    var todayVolume = 0L
    var todayAmount = BigDecimal.ZERO
    var yesterdayCount = 0
    var yesterdayVolume = 0L
    var yesterdayAmount = BigDecimal.ZERO
    orders.forEach { order ->
        val isToday =
            order.createTime >= boundaries.todayStart &&
                order.createTime < boundaries.tomorrowStart
        val isYesterday =
            order.createTime >= boundaries.yesterdayStart &&
                order.createTime < boundaries.todayStart
        when {
            isToday -> {
                todayCount += 1
                todayVolume += order.volumeMl
                todayAmount = todayAmount.add(order.amountYuan)
            }

            isYesterday -> {
                yesterdayCount += 1
                yesterdayVolume += order.volumeMl
                yesterdayAmount = yesterdayAmount.add(order.amountYuan)
            }
        }
    }
    return PenguinLifeWaterHomeStats(
        today = PenguinLifeWaterDayStats(todayCount, todayVolume, todayAmount),
        yesterday = PenguinLifeWaterDayStats(yesterdayCount, yesterdayVolume, yesterdayAmount),
    )
}
