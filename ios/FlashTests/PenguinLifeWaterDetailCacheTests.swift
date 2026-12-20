import XCTest
@testable import Flash

final class PenguinLifeWaterDetailCacheTests: XCTestCase {
    private let suiteName = "PenguinLifeWaterDetailCacheTests"
    private var preferences: FlashPreferences!

    override func setUp() {
        super.setUp()
        preferences = makeTestPreferences(suiteName)
    }

    override func tearDown() {
        UserDefaults(suiteName: suiteName)?.removePersistentDomain(forName: suiteName)
        super.tearDown()
    }

    private func detail(_ orderId: String) -> [String: JSONValue] {
        ["orderId": .string(orderId)]
    }

    func testPutGetRoundTrip() async {
        let cache = PenguinLifeWaterDetailCache(preferences: preferences)
        await cache.put("o1", detail: detail("o1"))
        let restored = await cache.get("o1")
        XCTAssertEqual(restored, detail("o1"))
    }

    func testGetMissingReturnsNil() async {
        let cache = PenguinLifeWaterDetailCache(preferences: preferences)
        let value = await cache.get("absent")
        XCTAssertNil(value)
    }

    func testLruEvictsOldestBeyondCapacity() async {
        let cache = PenguinLifeWaterDetailCache(preferences: preferences)
        for index in 0..<66 {
            await cache.put("o\(index)", detail: detail("o\(index)"))
        }
        let evicted0 = await cache.get("o0")
        let evicted1 = await cache.get("o1")
        let kept = await cache.get("o65")
        XCTAssertNil(evicted0)
        XCTAssertNil(evicted1)
        XCTAssertEqual(kept, detail("o65"))
    }

    func testGetPromotesRecencyBeforeEviction() async {
        let cache = PenguinLifeWaterDetailCache(preferences: preferences)
        for index in 0..<64 {
            await cache.put("o\(index)", detail: detail("o\(index)"))
        }
        _ = await cache.get("o0")
        await cache.put("o64", detail: detail("o64"))
        let keptOldestTouched = await cache.get("o0")
        let evicted = await cache.get("o1")
        XCTAssertEqual(keptOldestTouched, detail("o0"))
        XCTAssertNil(evicted)
    }

    func testDiskPersistsAcrossInstances() async {
        let first = PenguinLifeWaterDetailCache(preferences: preferences)
        await first.put("o1", detail: [
            "waterUse": .object(["originalValue": .number(300)]),
        ])
        await first.flush()
        let second = PenguinLifeWaterDetailCache(preferences: preferences)
        await second.ensureLoaded()
        let restored = await second.get("o1")
        XCTAssertEqual(restored?["waterUse"], .object(["originalValue": .number(300)]))
    }

    func testDiskBatchFlushRestoresAllEntriesInNewInstance() async {
        let first = PenguinLifeWaterDetailCache(preferences: preferences)
        await first.put("o1", detail: detail("o1"))
        await first.put("o2", detail: detail("o2"))
        await first.flush()
        let second = PenguinLifeWaterDetailCache(preferences: preferences)
        await second.ensureLoaded()
        let restored1 = await second.get("o1")
        let restored2 = await second.get("o2")
        XCTAssertEqual(restored1, detail("o1"))
        XCTAssertEqual(restored2, detail("o2"))
    }

    func testDiskClearRemovesPersistedEntries() async {
        let first = PenguinLifeWaterDetailCache(preferences: preferences)
        await first.put("o1", detail: detail("o1"))
        await first.flush()
        await first.clear()
        let second = PenguinLifeWaterDetailCache(preferences: preferences)
        await second.ensureLoaded()
        let restored = await second.get("o1")
        XCTAssertNil(restored)
    }

    func testCorruptDiskCacheIsIgnored() async {
        preferences.set("not-json", forKey: "water_detail_cache")
        let cache = PenguinLifeWaterDetailCache(preferences: preferences)
        await cache.ensureLoaded()
        let value = await cache.get("o1")
        XCTAssertNil(value)
    }

    func testClearRemovesMemoryAndDisk() async {
        let cache = PenguinLifeWaterDetailCache(preferences: preferences)
        await cache.put("o1", detail: detail("o1"))
        await cache.clear()
        let value = await cache.get("o1")
        XCTAssertNil(value)
        XCTAssertNil(preferences.string(forKey: "water_detail_cache"))
        let reloaded = PenguinLifeWaterDetailCache(preferences: preferences)
        await reloaded.ensureLoaded()
        let restored = await reloaded.get("o1")
        XCTAssertNil(restored)
    }

    func testWaterOriginalValueMlAndAmount() {
        let detail: [String: JSONValue] = [
            "waterUse": .object(["originalValue": .number(300)]),
            "payPrice": .string("0.50"),
            "tokenCoinDiscount": .string("¥0.20"),
        ]
        XCTAssertEqual(waterOriginalValueMl(detail), 300)
        XCTAssertEqual(waterDetailAmountYuan(detail), Decimal(string: "0.70"))
        XCTAssertNil(waterOriginalValueMl(["waterUse": .object(["originalValue": .number(0)])]))
        XCTAssertNil(waterOriginalValueMl([:]))
    }
}