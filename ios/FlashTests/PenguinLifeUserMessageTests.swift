import XCTest
@testable import Flash

final class PenguinLifeUserMessageTests: XCTestCase {
    func testBusinessErrorPassesThroughServerMessage() {
        let error = PenguinLifeError.business(code: 500, message: "服务繁忙")
        XCTAssertEqual(penguinLifeUserMessage(error), "服务繁忙")
        XCTAssertEqual(penguinLifeBusinessMessageOrNull(error), "服务繁忙")
    }

    func testBlankBusinessMessageFallsBackToNetworkCopy() {
        let blank = PenguinLifeError.business(code: 500, message: "   ")
        XCTAssertNil(penguinLifeBusinessMessageOrNull(blank))
        XCTAssertEqual(penguinLifeUserMessage(blank), penguinLifeNetworkFailureMessage)
    }

    func testNetworkErrorHidesTechnicalDetail() {
        let error = PenguinLifeError.network("HTTP 502")
        XCTAssertNil(penguinLifeBusinessMessageOrNull(error))
        XCTAssertEqual(penguinLifeUserMessage(error), "网络异常，请稍后重试")
    }

    func testUnknownErrorMapsToNetworkCopy() {
        let error = NSError(domain: "test", code: 1, userInfo: [NSLocalizedDescriptionKey: "boom"])
        XCTAssertEqual(penguinLifeUserMessage(error), penguinLifeNetworkFailureMessage)
    }
}