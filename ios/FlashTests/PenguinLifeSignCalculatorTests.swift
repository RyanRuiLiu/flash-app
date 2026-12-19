import XCTest
@testable import Flash

final class PenguinLifeSignCalculatorTests: XCTestCase {
    private let calculator = PenguinLifeSignCalculator()

    func testSignMatchesKnownVector() {
        let sign = calculator.sign(encodedPath: "/test/path", token: "tok123", timestamp: "1700000000000")
        XCTAssertEqual(sign, "d02b0d237b94629b5929b0aea2953e1d7d3bd7ccd1f33e076d696f3d74b7bdfc")
    }

    func testSignNormalizesMissingLeadingSlash() {
        let withSlash = calculator.sign(encodedPath: "/user/info", token: "", timestamp: "1")
        let withoutSlash = calculator.sign(encodedPath: "user/info", token: "", timestamp: "1")
        XCTAssertEqual(withSlash, withoutSlash)
    }

    func testSignChangesWithTokenAndTimestamp() {
        let base = calculator.sign(encodedPath: "/user/info", token: "a", timestamp: "1")
        XCTAssertNotEqual(base, calculator.sign(encodedPath: "/user/info", token: "b", timestamp: "1"))
        XCTAssertNotEqual(base, calculator.sign(encodedPath: "/user/info", token: "a", timestamp: "2"))
        XCTAssertEqual(base.count, 64)
    }

    func testOrderRiskSignDependsOnRiskFields() {
        let base = calculator.orderRiskSign(
            token: "t", timestamp: "1", imei: "1001", lat: "31.9", lng: "121.4",
            categoryCode: "00", encodedPath: "/goods/order/create"
        )
        let otherCategory = calculator.orderRiskSign(
            token: "t", timestamp: "1", imei: "1001", lat: "31.9", lng: "121.4",
            categoryCode: "04", encodedPath: "/goods/order/create"
        )
        XCTAssertEqual(base.count, 64)
        XCTAssertNotEqual(base, otherCategory)
        XCTAssertNotEqual(base, calculator.sign(encodedPath: "/goods/order/create", token: "t", timestamp: "1"))
    }
}