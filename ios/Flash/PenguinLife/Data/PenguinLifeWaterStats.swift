import Foundation

private let waterStatsLogger = FlashLogger(name: "PenguinLifeWaterStats")

/// 单窗口饮水统计：次数、饮水量（ml）、金额（元）。
struct PenguinLifeWaterDayStats: Equatable {
    var orderCount: Int = 0
    var volumeMl: Int64 = 0
    var amountYuan: Decimal = .zero
}

/// 饮水统计：今日 / 昨日 / 近 7 天三个独立窗口。
struct PenguinLifeWaterHomeStats: Equatable {
    var today: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats()
    var yesterday: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats()
    var last7Days: PenguinLifeWaterDayStats = PenguinLifeWaterDayStats()
}

/// 计入统计的饮水订单。
struct PenguinLifeWaterIncludedOrder: Equatable {
    let createTime: Date
    let volumeMl: Int64
    let amountYuan: Decimal
    let machineName: String?
    let goodsId: String?
}

/// 统计窗口边界（系统时区）：今日起点 / 昨日起点 / 近 7 天起点 / 明日起点。
struct PenguinLifeWaterDayBoundaries: Equatable {
    let todayStart: Date
    let yesterdayStart: Date
    let last7DaysStart: Date
    let tomorrowStart: Date

    init(now: Date = Date(), timeZone: TimeZone = .current) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let today = calendar.startOfDay(for: now)
        todayStart = today
        yesterdayStart = calendar.date(byAdding: .day, value: -1, to: today) ?? today
        last7DaysStart = calendar.date(byAdding: .day, value: -Self.sevenDaySpanDays, to: today) ?? today
        tomorrowStart = calendar.date(byAdding: .day, value: 1, to: today) ?? today
    }

    private static let sevenDaySpanDays = 6
}

private let mlPerLiter = 1000.0

/// 解析订单 createTime（`yyyy-MM-dd HH:mm:ss`）；格式不合法返回 nil。
func parseWaterCreateTime(_ raw: String?, timeZone: TimeZone = .current) -> Date? {
    guard let raw else { return nil }
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.calendar = Calendar(identifier: .gregorian)
    formatter.timeZone = timeZone
    formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
    if let date = formatter.date(from: raw) {
        return date
    }
    OperationTrace.failure(waterStatsLogger, nil, "订单创建时间解析失败 raw=\(raw)")
    return nil
}

/// 水量 ml → L 文本（两位小数）。
func formatWaterVolumeLiter(_ volumeMl: Int64) -> String {
    String(format: "%.2fL", locale: Locale(identifier: "en_US_POSIX"), Double(volumeMl) / mlPerLiter)
}

/// 金额元 → ￥文本（两位小数）。
func formatWaterAmountYuan(_ amountYuan: Decimal) -> String {
    String(
        format: "￥%.2f",
        locale: Locale(identifier: "en_US_POSIX"),
        NSDecimalNumber(decimal: amountYuan).doubleValue
    )
}

/// 按窗口聚合订单：每个窗口独立判定与累加（近 7 天包含今日与昨日订单）。
func aggregateWaterStats(
    orders: [PenguinLifeWaterIncludedOrder],
    boundaries: PenguinLifeWaterDayBoundaries
) -> PenguinLifeWaterHomeStats {
    var today = PenguinLifeWaterDayStats()
    var yesterday = PenguinLifeWaterDayStats()
    var last7Days = PenguinLifeWaterDayStats()
    for order in orders {
        let time = order.createTime
        let inToday = time >= boundaries.todayStart && time < boundaries.tomorrowStart
        let inYesterday = time >= boundaries.yesterdayStart && time < boundaries.todayStart
        let inLast7Days = time >= boundaries.last7DaysStart && time < boundaries.tomorrowStart
        if inToday {
            today.orderCount += 1
            today.volumeMl += order.volumeMl
            today.amountYuan += order.amountYuan
        }
        if inYesterday {
            yesterday.orderCount += 1
            yesterday.volumeMl += order.volumeMl
            yesterday.amountYuan += order.amountYuan
        }
        if inLast7Days {
            last7Days.orderCount += 1
            last7Days.volumeMl += order.volumeMl
            last7Days.amountYuan += order.amountYuan
        }
    }
    return PenguinLifeWaterHomeStats(today: today, yesterday: yesterday, last7Days: last7Days)
}

/// 喝水记录卡筛选循环（传入清单反向：全部 → 最后一个设备 → … → 第一个设备 → 全部）。
///
/// goodsId 不在清单内（清单变更后残留的持久化记录）按「全部」处理。
func nextWaterFilterGoodsId(current: String?, devices: [PenguinLifeDevice]) -> String? {
    guard let index = devices.firstIndex(where: { $0.goodsId == current }) else {
        return devices.last?.goodsId
    }
    return index > 0 ? devices[index - 1].goodsId : nil
}