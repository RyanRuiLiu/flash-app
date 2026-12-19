import XCTest
@testable import Flash

final class PenguinLifeWaterPaginationTests: XCTestCase {
    private let zone = TimeZone(identifier: "Asia/Shanghai")!
    private let now = parseWaterCreateTime("2026-11-14 12:00:00", timeZone: TimeZone(identifier: "Asia/Shanghai")!)!
    private let suiteName = "PenguinLifeWaterPaginationTests"
    private var preferences: FlashPreferences!

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
        preferences = makeTestPreferences(suiteName)
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    private func makeRepository() -> PenguinLifeWaterRepositoryImpl {
        PenguinLifeWaterRepositoryImpl(
            remote: makeStubPenguinLifeRemote(),
            detailCache: PenguinLifeWaterDetailCache(preferences: preferences),
            now: { [now] in now },
            timeZone: zone
        )
    }

    private func createTime(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = zone
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return formatter.string(from: date)
    }

    private func orderJson(
        id: String,
        hoursAgo: Double,
        goodsId: String = "1100953319"
    ) -> String {
        let time = now.addingTimeInterval(-hoursAgo * 3600)
        return """
        {"id":"\(id)","createTime":"\(createTime(time))","tradeOrderItem":[{"goodsId":"\(goodsId)"}]}
        """
    }

    private func page(_ items: [String]) -> String {
        """
        {"code":0,"msg":"成功","data":{"items":[\(items.joined(separator: ","))]},"t":1}
        """
    }

    private func enqueueDetails(_ count: Int) {
        for _ in 0..<count {
            StubURLProtocol.enqueue("""
            {"code":0,"msg":"成功","data":{"waterUse":{"originalValue":300},"payPrice":"0.50"},"t":1}
            """)
        }
    }

    func testRefreshShortPageStopsAndAggregates() async throws {
        StubURLProtocol.enqueue(page([
            orderJson(id: "o1", hoursAgo: 2),
            orderJson(id: "o2", hoursAgo: 3),
        ]))
        enqueueDetails(2)
        let repository = makeRepository()
        let snapshot = try await repository.refreshWaterOrders()
        XCTAssertEqual(snapshot.orders.count, 2)
        XCTAssertEqual(snapshot.orders.reduce(Int64(0)) { $0 + $1.volumeMl }, 600)
        XCTAssertEqual(snapshot.orders.reduce(Decimal.zero) { $0 + $1.amountYuan }, Decimal(string: "1.00"))
        XCTAssertEqual(snapshot.orders.compactMap { $0.goodsId }, ["1100953319", "1100953319"])
        XCTAssertEqual(repository.ordersSnapshot, snapshot)
        XCTAssertEqual(StubURLProtocol.requestCount, 3)
        let firstRequest = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(firstRequest.url?.path, "/order/list")
        let fields = firstRequest.formFields()
        XCTAssertEqual(fields["page"], "1")
        XCTAssertEqual(fields["pageSize"], "30")
        XCTAssertEqual(fields["orderStatus"], "")
        XCTAssertEqual(fields["displayTag"], "003")
        XCTAssertTrue(StubURLProtocol.requests.dropFirst().allSatisfy { $0.url?.path == "/order/detail" })
    }

    func testRefreshFullPageThenEarliestOutsideWindowStops() async throws {
        let firstPage = (1...30).map { index in
            orderJson(id: "a\(index)", hoursAgo: Double(index) + 1)
        }
        StubURLProtocol.enqueue(page(firstPage))
        StubURLProtocol.enqueue(page([
            orderJson(id: "old1", hoursAgo: 8 * 24),
            orderJson(id: "old2", hoursAgo: 8 * 24 + 5),
        ]))
        enqueueDetails(30)
        let repository = makeRepository()
        let snapshot = try await repository.refreshWaterOrders()
        XCTAssertEqual(snapshot.orders.count, 30)
        XCTAssertEqual(StubURLProtocol.requestCount, 32)
    }

    func testRefreshDetailFailureFailsWholeRefresh() async {
        StubURLProtocol.enqueue(page([orderJson(id: "o1", hoursAgo: 1)]))
        StubURLProtocol.enqueue("""
        {"code":2,"msg":"请登录"}
        """)
        let repository = makeRepository()
        do {
            _ = try await repository.refreshWaterOrders()
            XCTFail("expected failure")
        } catch {
            // 详情最终失败：整次刷新失败，不写部分统计。
        }
        XCTAssertNil(repository.ordersSnapshot)
    }

    func testRefreshListBusinessFailureFailsAndKeepsExistingSnapshot() async throws {
        StubURLProtocol.enqueue(page([orderJson(id: "o1", hoursAgo: 1)]))
        enqueueDetails(1)
        let repository = makeRepository()
        let first = try await repository.refreshWaterOrders()
        StubURLProtocol.reset()
        StubURLProtocol.enqueue("""
        {"code":2,"msg":"请登录"}
        """)

        do {
            _ = try await repository.refreshWaterOrders()
            XCTFail("expected business failure")
        } catch {
            // 列表业务失败：整次刷新失败，不得以空页覆盖既有快照。
        }
        XCTAssertEqual(repository.ordersSnapshot, first)
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
    }

    func testJSONValuePreservesLargeIntegerPrecision() throws {
        let json = Data(#"{"id":9223372036854775807,"amount":0.50}"#.utf8)
        let value = try PenguinLifeJson.decode(JSONValue.self, from: json)
        guard case .object(let object) = value else {
            XCTFail("expected object")
            return
        }
        XCTAssertEqual(object["id"]?.primitiveContent, "9223372036854775807")
        XCTAssertEqual(
            Decimal(string: object["amount"]?.primitiveContent ?? ""),
            Decimal(string: "0.5")
        )
        let items = parseWasherOrderListItems(.object(["list": .array([value])]))
        XCTAssertEqual(items.first?.field("id"), "9223372036854775807")
    }

    func testRefreshDetailRetriesOnceThenSucceeds() async throws {
        StubURLProtocol.enqueue(page([orderJson(id: "o1", hoursAgo: 1)]))
        StubURLProtocol.enqueue("""
        {"code":2,"msg":"请登录"}
        """)
        enqueueDetails(1)
        let repository = makeRepository()
        let snapshot = try await repository.refreshWaterOrders()
        XCTAssertEqual(snapshot.orders.count, 1)
        XCTAssertEqual(StubURLProtocol.requestCount, 3)
    }

    func testRefreshReusesCachedDetailOnSecondRefresh() async throws {
        StubURLProtocol.enqueue(page([orderJson(id: "o1", hoursAgo: 1)]))
        enqueueDetails(1)
        let repository = makeRepository()
        _ = try await repository.refreshWaterOrders()
        StubURLProtocol.enqueue(page([orderJson(id: "o1", hoursAgo: 1)]))
        let second = try await repository.refreshWaterOrders()
        XCTAssertEqual(second.orders.count, 1)
        XCTAssertEqual(StubURLProtocol.requestCount, 3)
    }

    func testRefreshMoreThanMaxPagesFailsWithIncompleteError() async {
        for pageIndex in 0..<10 {
            let items = (0..<30).map { itemIndex in
                orderJson(id: "p\(pageIndex)-\(itemIndex)", hoursAgo: 0.5)
            }
            StubURLProtocol.enqueue(page(items))
        }
        let repository = makeRepository()
        do {
            _ = try await repository.refreshWaterOrders()
            XCTFail("expected pagination incomplete")
        } catch let error as PenguinLifeWaterPaginationIncompleteError {
            XCTAssertEqual(error.errorDescription, "饮水订单过多，无法完成摘要统计")
        } catch {
            XCTFail("unexpected error: \(error)")
        }
        XCTAssertEqual(StubURLProtocol.requestCount, 10)
        XCTAssertNil(repository.ordersSnapshot)
    }

    func testClearCachesRemovesSnapshotAndDetailCache() async throws {
        StubURLProtocol.enqueue(page([orderJson(id: "o1", hoursAgo: 1)]))
        enqueueDetails(1)
        let repository = makeRepository()
        _ = try await repository.refreshWaterOrders()
        await repository.clearCaches()
        XCTAssertNil(repository.ordersSnapshot)
        XCTAssertNil(preferences.string(forKey: "water_detail_cache"))
    }
}