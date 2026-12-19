import XCTest
@testable import Flash

final class PenguinLifeDispenseAdmissionTests: XCTestCase {
    private func detail(
        deviceErrorCode: String? = nil,
        deviceErrorMsg: String? = nil,
        payment: String? = "after",
        orgId: String? = "100",
        imei: String? = "imei-1",
        shopId: String? = "shop-1",
        categoryCode: String? = "04"
    ) -> PenguinLifeGoodsDetailSnapshot {
        PenguinLifeGoodsDetailSnapshot(
            goodsId: "1",
            name: "设备",
            imei: imei,
            orgId: orgId,
            shopId: shopId,
            deviceErrorCode: deviceErrorCode,
            deviceErrorMsg: deviceErrorMsg,
            categoryCode: categoryCode,
            payment: payment,
            supportAppUserFinish: true,
            flowmeter: nil
        )
    }

    private func assertBlocked(
        _ expression: @autoclosure () throws -> PenguinLifeWaterAdmissionIdentity,
        _ expectedMessage: String,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        XCTAssertThrowsError(try expression(), file: file, line: line) { error in
            XCTAssertEqual((error as? PenguinLifeAdmissionBlockedError)?.message, expectedMessage, file: file, line: line)
        }
    }

    func testRouteEmptyOrZeroCodeAvailable() {
        XCTAssertEqual(detail(deviceErrorCode: nil).goodsRoute, .available)
        XCTAssertEqual(detail(deviceErrorCode: "0").goodsRoute, .available)
    }

    func testRouteSoftInUseAvailable() {
        XCTAssertEqual(detail(deviceErrorCode: "2").goodsRoute, .available)
        XCTAssertEqual(detail(deviceErrorCode: "4109").goodsRoute, .available)
    }

    func testRouteHardCodeBlockedWithServerMessage() {
        XCTAssertEqual(
            detail(deviceErrorCode: "4204", deviceErrorMsg: "服务端原文").goodsRoute,
            .blockedTip(message: "服务端原文")
        )
    }

    func testRouteHardCodeBlockedWithCodeMessage() {
        XCTAssertEqual(
            detail(deviceErrorCode: "4204").goodsRoute,
            .blockedTip(message: "设备离线，请检查设备是否通电，通电后约3分钟完成联网")
        )
    }

    func testSoftInUseMessageOnlyForSoftCodes() {
        XCTAssertEqual(detail(deviceErrorCode: "2").softInUseMessage, "设备工作中，请更换设备使用")
        XCTAssertNil(detail(deviceErrorCode: nil).softInUseMessage)
        XCTAssertNil(detail(deviceErrorCode: "4204").softInUseMessage)
    }

    func testValidateIdentityPass() throws {
        let identity = try validateAfterPaymentIdentity(detail())
        XCTAssertEqual(identity, PenguinLifeWaterAdmissionIdentity(orgId: 100, imei: "imei-1", shopId: "shop-1"))
    }

    func testValidateIdentityFailures() {
        assertBlocked(try validateAfterPaymentIdentity(detail(payment: "pre")), "该设备不支持后付开阀")
        assertBlocked(try validateAfterPaymentIdentity(detail(orgId: nil)), "无法获取店铺信息，暂不能开阀")
        assertBlocked(try validateAfterPaymentIdentity(detail(imei: "")), "无法获取设备编号，暂不能开阀")
        assertBlocked(try validateAfterPaymentIdentity(detail(shopId: nil)), "无法获取店铺编号，暂不能开阀")
    }

    func testBlockFreshSoftInUseBlocked() {
        XCTAssertThrowsError(
            try blockFreshIfSoftInUse(detail(deviceErrorCode: "2"), admissionMode: .fresh)
        ) { error in
            XCTAssertEqual((error as? PenguinLifeAdmissionBlockedError)?.message, "设备工作中，请更换设备使用")
        }
    }

    func testBlockFreshCleanOrResumePass() throws {
        XCTAssertNoThrow(try blockFreshIfSoftInUse(detail(), admissionMode: .fresh))
        XCTAssertNoThrow(try blockFreshIfSoftInUse(detail(deviceErrorCode: "2"), admissionMode: .resume))
    }

    func testExtAttrParsers() {
        let raw = "{\"flowmeter\":1,\"level\":[{\"price\":\"0.05\"}]}"
        XCTAssertEqual(parseGoodsDetailFlowmeter(raw), 1)
        XCTAssertEqual(parseSkuBillingRate(raw), "0.05")
        XCTAssertNil(parseGoodsDetailFlowmeter("{}"))
        XCTAssertNil(parseSkuBillingRate("{}"))
        XCTAssertNil(parseSkuBillingRate(nil))
    }

    func testSelectWaterSkuItemPrefersDrinkingFeature() throws {
        let json = """
        [
          {"skuId":1,"name":"普通","feature":"洗浴","extAttr":"{\\"level\\":[{\\"price\\":\\"0.10\\"}]}"},
          {"skuId":2,"name":"饮水","feature":"饮水专用","extAttr":"{\\"level\\":[{\\"price\\":\\"0.05\\"}]}"}
        ]
        """
        let items = try PenguinLifeJson.decode([PenguinLifeGoodsSkuDto].self, from: Data(json.utf8))
        let selected = selectWaterSkuItem(items)
        XCTAssertEqual(selected?.skuId, 2)
        let snapshot = selected?.toGoodsSkuSnapshot(goodsId: "1100953319")
        XCTAssertEqual(snapshot?.billingRate, "0.05")
        XCTAssertEqual(snapshot?.skuId, "2")
        XCTAssertNil(selectWaterSkuItem([]))
    }

    func testUnlockDtoMissingIdsThrows() throws {
        let json = Data("{\"msgId\":\" \",\"orderNo\":\"o-1\"}".utf8)
        let dto = try PenguinLifeJson.decode(PenguinLifeWaterUnlockDto.self, from: json)
        XCTAssertThrowsError(try dto.toWaterUnlockSnapshot())
        let ok = try PenguinLifeJson.decode(
            PenguinLifeWaterUnlockDto.self,
            from: Data("{\"msgId\":\"m-1\",\"orderNo\":\"o-1\"}".utf8)
        )
        XCTAssertEqual(try ok.toWaterUnlockSnapshot(), PenguinLifeWaterUnlockSnapshot(msgId: "m-1", orderNo: "o-1"))
    }

    func testWaterSyncDtoWeakAmountDecodesAsString() throws {
        let dto = try PenguinLifeJson.decode(
            PenguinLifeWaterSyncDto.self,
            from: Data("{\"status\":3,\"workStatus\":\"2\",\"amount\":0.05,\"identify\":\"o-9\"}".utf8)
        )
        let snapshot = dto.toWaterSyncSnapshot()
        XCTAssertEqual(snapshot.status, 3)
        XCTAssertEqual(snapshot.workStatus, 2)
        XCTAssertEqual(snapshot.amount, "0.05")
        XCTAssertEqual(snapshot.identify, "o-9")
    }

    func testOrderSyncDtoWeakCodeDecodesAsString() throws {
        let dto = try PenguinLifeJson.decode(
            PenguinLifeOrderSyncDto.self,
            from: Data("{\"code\":0,\"messageId\":\"m\"}".utf8)
        )
        XCTAssertEqual(dto.toOrderSyncSnapshot().code, "0")
    }
}