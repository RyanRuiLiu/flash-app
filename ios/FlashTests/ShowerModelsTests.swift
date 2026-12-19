import XCTest
@testable import Flash

/// 领域模型与纯函数回归：失败文案、会话展示、密码规则、水控板位义与信封归一。
final class ShowerModelsTests: XCTestCase {
    // MARK: - 失败文案

    func testFailureMessage_businessErrorCarriesServerText() {
        XCTAssertEqual(showerFailureMessage(ShowerBusinessError("账号占用")), "账号占用")
    }

    func testFailureMessage_blankBusinessMessageFallsBackToNetwork() {
        XCTAssertEqual(
            showerFailureMessage(ShowerBusinessError("")),
            "网络异常，请稍后重试"
        )
        XCTAssertEqual(
            showerFailureMessage(ShowerBusinessError("   \n")),
            "网络异常，请稍后重试"
        )
    }

    func testFailureMessage_transportFamilyFallsBackToNetwork() {
        XCTAssertEqual(
            showerFailureMessage(URLError(.cannotFindHost)),
            "网络异常，请稍后重试"
        )
        XCTAssertEqual(
            showerFailureMessage(NSError(domain: "test", code: 1)),
            "网络异常，请稍后重试"
        )
    }

    // MARK: - 账号会话

    func testAccountLabel_withNameAndUsername_showsNameWithUsername() {
        let session = ShowerAuthSession(username: "ryan", name: "Ryan")
        XCTAssertEqual(session.accountLabel, "Ryan（ryan）")
    }

    func testAccountLabel_withSameNameAndUsername_keepsNameWithUsername() {
        let session = ShowerAuthSession(username: "ryan", name: "ryan")
        XCTAssertEqual(session.accountLabel, "ryan（ryan）")
    }

    func testAccountLabel_withoutName_usesUsername() {
        let session = ShowerAuthSession(username: "ryan", name: "")
        XCTAssertEqual(session.accountLabel, "ryan")
    }

    func testAccountLabel_withoutUsername_usesName() {
        let session = ShowerAuthSession(username: "", name: "Ryan")
        XCTAssertEqual(session.accountLabel, "Ryan")
    }

    func testIsLoggedIn_requiresBothTokens() {
        XCTAssertFalse(ShowerAuthSession().isLoggedIn)
        XCTAssertFalse(ShowerAuthSession(accessToken: "access").isLoggedIn)
        XCTAssertFalse(ShowerAuthSession(refreshToken: "refresh").isLoggedIn)
        XCTAssertTrue(ShowerAuthSession(accessToken: "access", refreshToken: "refresh").isLoggedIn)
        XCTAssertFalse(ShowerAuthSession(accessToken: "  ", refreshToken: "refresh").isLoggedIn)
    }

    func testSessionDecode_missingFieldsDefaultToEmpty() throws {
        let decoded = try JSONDecoder().decode(
            ShowerAuthSession.self,
            from: Data(#"{"accessToken":"access-1","subject":"sub-1"}"#.utf8)
        )
        XCTAssertEqual(decoded.accessToken, "access-1")
        XCTAssertEqual(decoded.refreshToken, "")
        XCTAssertEqual(decoded.subject, "sub-1")
        XCTAssertEqual(decoded.username, "")
        XCTAssertEqual(decoded.name, "")
    }

    func testJsonSupportInt_rejectsOverflowAndFraction() {
        XCTAssertEqual(ShowerJsonSupport.int(NSNumber(value: 42)), 42)
        XCTAssertEqual(ShowerJsonSupport.int("42"), 42)
        XCTAssertNil(ShowerJsonSupport.int(NSNumber(value: 1.5)))
        XCTAssertNil(ShowerJsonSupport.int(NSNumber(value: Double(Int.max))))
        XCTAssertNil(ShowerJsonSupport.int(NSNumber(value: -1.0e20)))
        XCTAssertNil(ShowerJsonSupport.int(NSNumber(value: true)))
    }

    // MARK: - 凭据规则

    func testIsValidPassword_onlySixAsciiDigits() {
        XCTAssertTrue(ShowerCredentials.isValidPassword("123456"))
        XCTAssertTrue(ShowerCredentials.isValidPassword("000000"))
        XCTAssertFalse(ShowerCredentials.isValidPassword("12345"))
        XCTAssertFalse(ShowerCredentials.isValidPassword("1234567"))
        XCTAssertFalse(ShowerCredentials.isValidPassword("12345a"))
        XCTAssertFalse(ShowerCredentials.isValidPassword("123 45"))
        XCTAssertFalse(ShowerCredentials.isValidPassword("١٢٣٤٥٦"))
    }

    func testNormalizePasswordInput_keepsDigitsOnlyAndTruncatesSix() {
        XCTAssertEqual(ShowerCredentials.normalizePasswordInput("12a34b5c67"), "123456")
        XCTAssertEqual(ShowerCredentials.normalizePasswordInput("１２3４"), "1234")
        XCTAssertEqual(ShowerCredentials.normalizePasswordInput("654321"), "654321")
    }

    func testCredentialPairDecode_missingFieldsDefaultToEmpty() throws {
        let decoded = try JSONDecoder().decode(
            ShowerCredentialPair.self,
            from: Data(#"{"studentId":"1001"}"#.utf8)
        )
        XCTAssertEqual(decoded.studentId, "1001")
        XCTAssertEqual(decoded.password, "")
    }

    // MARK: - 水控板状态

    func testKnownStatus_lowBitsOnly() {
        XCTAssertFalse(isKnownWaterStatus(nil))
        for status in 0x00...0x07 {
            XCTAssertTrue(isKnownWaterStatus(status), "status=\(status)")
        }
        for status in stride(from: 0x08, through: 0x80, by: 0x08) {
            XCTAssertFalse(isKnownWaterStatus(status), "status=\(status)")
        }
    }

    func testAuthorized_onlyLowAuthBit() {
        XCTAssertTrue(isWaterAuthorized(0x01))
        XCTAssertTrue(isWaterAuthorized(0x03))
        XCTAssertFalse(isWaterAuthorized(0x02))
        XCTAssertFalse(isWaterAuthorized(0x00))
        XCTAssertFalse(isWaterAuthorized(nil))
        XCTAssertFalse(isWaterAuthorized(0x09))
    }

    func testResultText_openByStatus() {
        XCTAssertEqual(
            waterActionResultText(action: .open, status: 0x03),
            "已授权出水，请先关闭电磁阀再重新打开出水"
        )
        XCTAssertEqual(
            waterActionResultText(action: .open, status: 0x01),
            "已授权出水，打开电磁阀即可出水"
        )
        XCTAssertEqual(
            waterActionResultText(action: .open, status: nil),
            "已授权出水，打开电磁阀即可出水"
        )
        XCTAssertEqual(
            waterActionResultText(action: .open, status: 0x08),
            "已授权出水，打开电磁阀即可出水"
        )
    }

    func testResultText_closeByStatus() {
        XCTAssertEqual(
            waterActionResultText(action: .close, status: 0x02),
            "已断水，电磁阀仍打开，再按一次即可关闭"
        )
        XCTAssertEqual(waterActionResultText(action: .close, status: 0x00), "已断水")
        XCTAssertEqual(waterActionResultText(action: .close, status: nil), "已断水")
    }

    // MARK: - 命令结果信封

    func testEnvelope_requiresStatus() {
        XCTAssertThrowsError(try ShowerApiEnvelope.parse(#"{"terminal_message":"x"}"#))
        let envelope = try? ShowerApiEnvelope.parse(#"{"status":"ok"}"#)
        XCTAssertEqual(envelope, ShowerApiEnvelope(status: "ok"))
        XCTAssertTrue(envelope?.isOk == true)
        XCTAssertFalse(ShowerApiEnvelope(status: "failed").isOk)
    }

    func testEnvelope_toastTextNormalizesAndFallsBack() {
        let envelope = ShowerApiEnvelope(
            status: "ok",
            terminalMessage: "分配\n成功，  请知悉\r\n"
        )
        XCTAssertEqual(envelope.toastText(fallback: "操作成功"), "分配 成功， 请知悉")

        let blank = ShowerApiEnvelope(status: "ok", terminalMessage: "  \n ")
        XCTAssertEqual(blank.toastText(fallback: "操作成功"), "操作成功")
        XCTAssertEqual(
            blank.toastText(fallback: " 回退\n文案 "),
            "回退 文案"
        )
    }

    func testEnvelope_parsesReasonAndTerminalMessage() throws {
        let envelope = try ShowerApiEnvelope.parse(
            #"{"status":"failed","reason_code":"E1","terminal_message":"账号占用"}"#
        )
        XCTAssertEqual(envelope.status, "failed")
        XCTAssertEqual(envelope.reasonCode, "E1")
        XCTAssertEqual(envelope.terminalMessage, "账号占用")
    }

    // MARK: - 弱类型 JSON 字段

    func testJsonSupport_readsNumbersBooleansAndStrings() {
        let object: [String: Any] = [
            "int": 3,
            "double": 3.5,
            "bool": true,
            "stringInt": "5",
            "stringBool": "false",
            "null": NSNull(),
        ]
        XCTAssertEqual(ShowerJsonSupport.string(object["int"]), "3")
        XCTAssertEqual(ShowerJsonSupport.string(object["double"]), "3.5")
        XCTAssertEqual(ShowerJsonSupport.string(object["bool"]), "true")
        XCTAssertNil(ShowerJsonSupport.string(object["null"]))
        XCTAssertEqual(ShowerJsonSupport.int(object["int"]), 3)
        XCTAssertNil(ShowerJsonSupport.int(object["double"]))
        XCTAssertNil(ShowerJsonSupport.int(object["bool"]))
        XCTAssertEqual(ShowerJsonSupport.int(object["stringInt"]), 5)
        XCTAssertEqual(ShowerJsonSupport.bool(object["bool"]), true)
        XCTAssertEqual(ShowerJsonSupport.bool(object["stringBool"]), false)
        XCTAssertNil(ShowerJsonSupport.bool(object["int"]))
        XCTAssertNil(ShowerJsonSupport.bool(object["null"]))
    }
}