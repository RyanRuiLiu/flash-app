import XCTest
@testable import Flash

final class XinghuoEnvelopeTests: XCTestCase {
    func testRequireOkSuccessAndServerMessage() throws {
        try XinghuoEnvelope(code: 0).requireOk()
        XCTAssertThrowsError(try XinghuoEnvelope(code: 1, msg: "账号或密码错误").requireOk()) { error in
            XCTAssertEqual(xinghuoUserMessage(error), "账号或密码错误")
        }
        XCTAssertThrowsError(try XinghuoEnvelope(code: 1, msg: nil).requireOk()) { error in
            XCTAssertEqual(xinghuoUserMessage(error), "操作失败")
        }
    }

    func testRequireDataDecodesPayload() throws {
        let envelope = XinghuoEnvelope(
            code: 0,
            data: JSONValue.object(["id": JSONValue.number(453)])
        )
        let bound = try envelope.requireData(XinghuoMachineBoundDto.self)
        XCTAssertEqual(bound.id, 453)
    }

    func testRequireDataMissingPayloadFails() {
        XCTAssertThrowsError(
            try XinghuoEnvelope(code: 0, data: nil).requireData(XinghuoMachineBoundDto.self)
        ) { error in
            guard case XinghuoError.business(let message) = error else {
                XCTFail("expected business error")
                return
            }
            XCTAssertEqual(message, "操作失败")
        }
        XCTAssertThrowsError(
            try XinghuoEnvelope(code: 0, data: JSONValue.null).requireData(XinghuoMachineBoundDto.self)
        )
    }

    func testSessionFlagsByCode() {
        XCTAssertTrue(XinghuoEnvelope(code: 0).isOk)
        XCTAssertTrue(XinghuoEnvelope(code: 401).isUnauthorized)
        XCTAssertFalse(XinghuoEnvelope(code: 401).isOk)
    }

    func testEnvelopeDecodesLenientFieldsAndUnknownKeys() throws {
        let json = """
        {"code":"0","msg":"ok","extra":1,"data":{"token":"tk-1","unknown":true}}
        """
        let envelope = try JSONDecoder().decode(XinghuoEnvelope.self, from: Data(json.utf8))
        XCTAssertTrue(envelope.isOk)
        XCTAssertEqual(envelope.msg, "ok")
        guard case .object(let payload) = envelope.data else {
            XCTFail("expected object payload")
            return
        }
        XCTAssertEqual(payload["token"]?.primitiveContent, "tk-1")
    }

    func testSessionDtoParsesSnakeCaseFields() throws {
        let json = """
        {"machine_id":"1101169506","category":"洗衣机","shop_id":"200103230",
         "token":"session-token","qr_upload_id":0,"extra":"ignored"}
        """
        let dto = try JSONDecoder().decode(XinghuoMachineSessionDto.self, from: Data(json.utf8))
        XCTAssertEqual(dto.machineId, "1101169506")
        XCTAssertEqual(dto.category, "洗衣机")
        XCTAssertEqual(dto.shopId, "200103230")
        XCTAssertEqual(dto.token, "session-token")
        XCTAssertEqual(dto.qrUploadId, 0)
    }
}