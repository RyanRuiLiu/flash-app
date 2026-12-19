import XCTest
@testable import Flash

final class PenguinLifeWaterSyncRepositoryTests: XCTestCase {
    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    func testUnlockSendsBodyAndRiskHeaders() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"msgId":"m-1","orderNo":"o-1"},"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        let promotions = "[{\"promotionType\":\"-6\"}]"
        let snapshot = try await repository.unlock(
            request: PenguinLifeWaterUnlockRequest(
                skuId: "sku-1",
                imei: "imei-1",
                lat: 32.0,
                lng: 120.0,
                promotionsJson: promotions
            )
        )
        XCTAssertEqual(snapshot, PenguinLifeWaterUnlockSnapshot(msgId: "m-1", orderNo: "o-1"))
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.url?.path, "/goods/water/unlock")
        let fields = request.formFields()
        XCTAssertEqual(fields["skuId"], "sku-1")
        XCTAssertEqual(fields["promotions"], promotions)
        XCTAssertEqual(request.value(forHTTPHeaderField: "imei"), "imei-1")
        XCTAssertEqual(request.value(forHTTPHeaderField: "categoryCode"), "04")
        XCTAssertEqual(request.value(forHTTPHeaderField: "lat"), "32.0")
        XCTAssertEqual(request.value(forHTTPHeaderField: "lng"), "120.0")
        XCTAssertFalse((request.value(forHTTPHeaderField: "orderRiskSign") ?? "").isEmpty)
        XCTAssertFalse((request.value(forHTTPHeaderField: "orderRiskTimestamp") ?? "").isEmpty)
    }

    func testUnlockMissingDataFails() async {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        do {
            _ = try await repository.unlock(
                request: PenguinLifeWaterUnlockRequest(
                    skuId: "sku-1",
                    imei: "imei-1",
                    lat: 0.0,
                    lng: 0.0,
                    promotionsJson: "[]"
                )
            )
            XCTFail("expected failure")
        } catch {
            // 缺 data 按失败处理。
        }
    }

    func testUnlockMissingMsgIdFails() async {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"msgId":"","orderNo":"o-1"},"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        do {
            _ = try await repository.unlock(
                request: PenguinLifeWaterUnlockRequest(
                    skuId: "sku-1",
                    imei: "imei-1",
                    lat: 0.0,
                    lng: 0.0,
                    promotionsJson: "[]"
                )
            )
            XCTFail("expected failure")
        } catch {
            // msgId 缺失按失败处理。
        }
    }

    func testMsgSyncNullDataReturnsNil() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":null,"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        let snapshot = try await repository.msgSync(msgId: "m-1")
        XCTAssertNil(snapshot)
    }

    func testWaterSyncParsesSnapshot() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"status":3,"workStatus":1,"amount":0.05,"identify":"o-9"},"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        let snapshot = try await repository.waterSync(skuId: "sku-1")
        XCTAssertEqual(snapshot?.status, 3)
        XCTAssertEqual(snapshot?.amount, "0.05")
        XCTAssertEqual(snapshot?.identify, "o-9")
    }

    func testPreSyncWaterNullDataFails() async {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":null,"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        do {
            _ = try await repository.preSyncWater(skuId: "sku-1")
            XCTFail("expected failure")
        } catch {
            // data 缺失不放行。
        }
    }

    func testEndWaterSendsGoodsId() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":true,"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        try await repository.endWater(goodsId: "goods-1")
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.url?.path, "/goods/endWater")
        XCTAssertEqual(request.formFields()["goodsId"], "goods-1")
    }

    func testCreateAfterPayAndOrderSync() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"orderId":"id-1","orderNo":"order-9","orderStatus":2,"payType":"15"},"t":1}
        """)
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"code":0,"messageId":"msg-1"},"t":1}
        """)
        let repository = PenguinLifeWaterSyncRepositoryImpl(remote: makeStubPenguinLifeRemote())
        let creating = try await repository.createAfterPay(orderNo: "order-9")
        XCTAssertEqual(creating.orderId, "id-1")
        XCTAssertEqual(creating.orderStatus, 2)
        XCTAssertEqual(creating.payType, "15")
        let sync = try await repository.orderSync(orderNo: "order-9", payType: "15")
        XCTAssertEqual(sync?.code, "0")
        XCTAssertEqual(sync?.messageId, "msg-1")
        XCTAssertEqual(StubURLProtocol.requests.first?.url?.path, "/order/afterPay/creating")
        XCTAssertEqual(StubURLProtocol.requests.last?.url?.path, "/order/sync")
        let syncFields = StubURLProtocol.requests.last?.formFields() ?? [:]
        XCTAssertEqual(syncFields["orderNo"], "order-9")
        XCTAssertEqual(syncFields["payType"], "15")
    }
}