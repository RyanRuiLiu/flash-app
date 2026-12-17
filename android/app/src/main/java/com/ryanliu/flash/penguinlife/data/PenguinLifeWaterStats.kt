package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.core.logging.OperationTrace
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWaterStats")

/** 单窗口饮水统计：次数、饮水量（ml）、金额（元）。 */
data class PenguinLifeWaterDayStats(
    val orderCount: Int = 0,
    val volumeMl: Long = 0L,
    val amountYuan: BigDecimal = BigDecimal.ZERO,
) {
    companion object {
        val EMPTY = PenguinLifeWaterDayStats()
    }
}

/** 饮水统计：今日 / 昨日 / 近 7 天三个独立窗口。 */
data class PenguinLifeWaterHomeStats(
    val today: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats.EMPTY,
    val yesterday: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats.EMPTY,
    val last7Days: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats.EMPTY,
)

/** 计入统计的饮水订单。 */
data class PenguinLifeWaterIncludedOrder(
    val createTime: LocalDateTime,
    val volumeMl: Long,
    val amountYuan: BigDecimal,
    val machineName: String? = null,
    val goodsId: String? = null,
)

/** 统计窗口边界（系统时区）：今日起点 / 昨日起点 / 近 7 天起点 / 明日起点。 */
class PenguinLifeWaterDayBoundaries(
    zoneId: ZoneId,
) {
    val todayStart: LocalDateTime = LocalDateTime.now(zoneId).toLocalDate().atStartOfDay()
    val yesterdayStart: LocalDateTime = todayStart.minusDays(1)
    val last7DaysStart: LocalDateTime = todayStart.minusDays(SEVEN_DAY_SPAN_DAYS)
    val tomorrowStart: LocalDateTime = todayStart.plusDays(1)
}

private val CREATE_TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        "yyyy-MM-dd HH:mm:ss",
    )

private const val ML_PER_LITER = 1000.0
private const val SEVEN_DAY_SPAN_DAYS = 6L

/** 解析订单 createTime（`yyyy-MM-dd HH:mm:ss`）；格式不合法返回 null。 */
fun parseWaterCreateTime(raw: String?): LocalDateTime? =
    raw?.let {
        runCatching { LocalDateTime.parse(it, CREATE_TIME_FORMAT) }
            .onFailure { error ->
                OperationTrace.failure(log, error, "订单创建时间解析失败 raw={}", it)
            }.getOrNull()
    }

/** 水量 ml → L 文本（两位小数）。 */
fun formatWaterVolumeLiter(volumeMl: Long): String = "%.2fL".format(volumeMl / ML_PER_LITER)

/** 金额元 → ￥文本（两位小数）。 */
fun formatWaterAmountYuan(amountYuan: BigDecimal): String = "￥%.2f".format(amountYuan)

/**
 * 按窗口聚合订单：每个窗口独立判定与累加（近 7 天包含今日与昨日订单）。
 */
fun aggregateWaterStats(
    orders: List<PenguinLifeWaterIncludedOrder>,
    boundaries: PenguinLifeWaterDayBoundaries,
): PenguinLifeWaterHomeStats {
    var todayCount = 0
    var todayVolume = 0L
    var todayAmount = BigDecimal.ZERO
    var yesterdayCount = 0
    var yesterdayVolume = 0L
    var yesterdayAmount = BigDecimal.ZERO
    var last7DaysCount = 0
    var last7DaysVolume = 0L
    var last7DaysAmount = BigDecimal.ZERO
    orders.forEach { order ->
        val time = order.createTime
        val inToday = time >= boundaries.todayStart && time < boundaries.tomorrowStart
        val inYesterday = time >= boundaries.yesterdayStart && time < boundaries.todayStart
        val inLast7Days = time >= boundaries.last7DaysStart && time < boundaries.tomorrowStart
        if (inToday) {
            todayCount += 1
            todayVolume += order.volumeMl
            todayAmount = todayAmount.add(order.amountYuan)
        }
        if (inYesterday) {
            yesterdayCount += 1
            yesterdayVolume += order.volumeMl
            yesterdayAmount = yesterdayAmount.add(order.amountYuan)
        }
        if (inLast7Days) {
            last7DaysCount += 1
            last7DaysVolume += order.volumeMl
            last7DaysAmount = last7DaysAmount.add(order.amountYuan)
        }
    }
    return PenguinLifeWaterHomeStats(
        today = PenguinLifeWaterDayStats(todayCount, todayVolume, todayAmount),
        yesterday = PenguinLifeWaterDayStats(yesterdayCount, yesterdayVolume, yesterdayAmount),
        last7Days = PenguinLifeWaterDayStats(last7DaysCount, last7DaysVolume, last7DaysAmount),
    )
}

/**
 * 喝水记录卡筛选循环（传入清单反向：全部 → 最后一个设备 → … → 第一个设备 → 全部）。
 *
 * goodsId 不在清单内（清单变更后残留的持久化记录）按「全部」处理。
 */
internal fun nextWaterFilterGoodsId(
    current: String?,
    devices: List<PenguinLifeDevice>,
): String? =
    when (val index = devices.indexOfFirst { device -> device.goodsId == current }) {
        -1 -> devices.lastOrNull()?.goodsId
        else -> devices.getOrNull(index - 1)?.goodsId
    }
