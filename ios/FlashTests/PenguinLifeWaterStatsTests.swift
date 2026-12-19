import XCTest
@testable import Flash

final class PenguinLifeWaterStatsTests: XCTestCase {
    private let zone = TimeZone(identifier: "Asia/Shanghai")!
    private let now = parseWaterCreateTime("2026-11-14 12:00:00", timeZone: TimeZone(identifier: "Asia/Shanghai")!)!

    private func boundaries() -> PenguinLifeWaterDayBoundaries {
        PenguinLifeWaterDayBoundaries(now: now, timeZone: zone)
    }

    private func orderAt(
        _ raw: String,
        volumeMl: Int64,
        amountYuan: String
    ) -> PenguinLifeWaterIncludedOrder {
        PenguinLifeWaterIncludedOrder(
            createTime: parseWaterCreateTime(raw, timeZone: zone)!,
            volumeMl: volumeMl,
            amountYuan: Decimal(string: amountYuan)!,
            machineName: nil,
            goodsId: nil
        )
    }

    func testBoundariesStartAtLocalMidnight() {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let value = boundaries()
        XCTAssertEqual(calendar.component(.hour, from: value.todayStart), 0)
        XCTAssertEqual(calendar.component(.minute, from: value.todayStart), 0)
        XCTAssertEqual(calendar.component(.hour, from: value.yesterdayStart), 0)
        XCTAssertEqual(calendar.component(.day, from: value.todayStart), 14)
        XCTAssertEqual(calendar.component(.day, from: value.yesterdayStart), 13)
        XCTAssertEqual(calendar.component(.day, from: value.last7DaysStart), 8)
        XCTAssertEqual(calendar.component(.day, from: value.tomorrowStart), 15)
    }

    func testAggregateSplitsTodayAndYesterday() {
        let orders = [
            orderAt("2026-11-14 08:00:00", volumeMl: 300, amountYuan: "0.00"),
            orderAt("2026-11-13 10:00:00", volumeMl: 200, amountYuan: "0.00"),
        ]
        let stats = aggregateWaterStats(orders: orders, boundaries: boundaries())
        XCTAssertEqual(stats.today.orderCount, 1)
        XCTAssertEqual(stats.today.volumeMl, 300)
        XCTAssertEqual(stats.yesterday.orderCount, 1)
        XCTAssertEqual(stats.yesterday.volumeMl, 200)
        XCTAssertEqual(stats.last7Days.orderCount, 2)
        XCTAssertEqual(stats.last7Days.volumeMl, 500)
    }

    func testAggregateSumsMultipleOrdersPerDay() {
        let orders = [
            orderAt("2026-11-14 01:00:00", volumeMl: 200, amountYuan: "0.50"),
            orderAt("2026-11-14 02:00:00", volumeMl: 100, amountYuan: "0.30"),
        ]
        let stats = aggregateWaterStats(orders: orders, boundaries: boundaries())
        XCTAssertEqual(stats.today.orderCount, 2)
        XCTAssertEqual(stats.today.volumeMl, 300)
        XCTAssertEqual(stats.today.amountYuan, Decimal(string: "0.80"))
    }

    func testAggregateIgnoresOrdersOutsideWindow() {
        let orders = [
            orderAt("2026-11-07 23:59:59", volumeMl: 400, amountYuan: "0.80"),
            orderAt("2026-11-12 23:00:00", volumeMl: 500, amountYuan: "1.00"),
            orderAt("2026-11-15 00:00:00", volumeMl: 600, amountYuan: "1.20"),
        ]
        let stats = aggregateWaterStats(orders: orders, boundaries: boundaries())
        XCTAssertEqual(stats.today.orderCount, 0)
        XCTAssertEqual(stats.yesterday.orderCount, 0)
        XCTAssertEqual(stats.last7Days.orderCount, 1)
        XCTAssertEqual(stats.last7Days.volumeMl, 500)
        XCTAssertEqual(stats.last7Days.amountYuan, Decimal(string: "1.00"))
    }

    func testParseCreateTimeValidAndInvalid() {
        let time = parseWaterCreateTime("2026-11-14 09:30:00", timeZone: zone)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        XCTAssertEqual(time.map { calendar.component(.hour, from: $0) }, 9)
        XCTAssertEqual(time.map { calendar.component(.minute, from: $0) }, 30)
        XCTAssertNil(parseWaterCreateTime("not-a-time", timeZone: zone))
        XCTAssertNil(parseWaterCreateTime(nil, timeZone: zone))
    }

    func testFormatters() {
        XCTAssertEqual(formatWaterVolumeLiter(300), "0.30L")
        XCTAssertEqual(formatWaterVolumeLiter(1000), "1.00L")
        XCTAssertEqual(formatWaterAmountYuan(Decimal(string: "0.05")!), "￥0.05")
        XCTAssertEqual(formatTokenCoinFen(1234), "12.34")
        XCTAssertEqual(formatTokenCoinFen(0), "0.00")
        XCTAssertEqual(formatTokenCoinFen(-1234), "-12.34")
    }

    func testFilterCycleReversesWaterFilterDevices() {
        let devices = PenguinLifeWaterFilterDevices.all
        XCTAssertEqual(nextWaterFilterGoodsId(current: nil, devices: devices), "1100953319")
        XCTAssertEqual(nextWaterFilterGoodsId(current: "1100953319", devices: devices), "1100953318")
        XCTAssertNil(nextWaterFilterGoodsId(current: "1100953318", devices: devices))
        XCTAssertEqual(nextWaterFilterGoodsId(current: "stale-goods-id", devices: devices), "1100953319")
        XCTAssertFalse(devices.contains { $0.goodsId == "1100953315" })
        XCTAssertEqual(devices.count, 2)
    }
}