import XCTest
@testable import Flash

final class PenguinLifeScanQrParserTests: XCTestCase {
    func testParsesRootAndSubdomainHosts() {
        XCTAssertEqual(
            PenguinLifeScanQrParser.parse(rawValue: "https://qiekj.com/x?IMEI=123"),
            PenguinLifeScanQrPayload(idType: .imei, value: "123")
        )
        XCTAssertEqual(
            PenguinLifeScanQrParser.parse(rawValue: "https://a.b.qiekj.com/any/path?SN=sn-1"),
            PenguinLifeScanQrPayload(idType: .sn, value: "sn-1")
        )
    }

    func testRejectsForeignAndSuffixLookalikeHosts() {
        XCTAssertNil(PenguinLifeScanQrParser.parse(rawValue: "https://notqiekj.com/?IMEI=1"))
        XCTAssertNil(PenguinLifeScanQrParser.parse(rawValue: "https://qiekj.com.evil.com/?IMEI=1"))
        XCTAssertNil(PenguinLifeScanQrParser.parse(rawValue: "not a url"))
        XCTAssertNil(PenguinLifeScanQrParser.parse(rawValue: "https://qiekj.com/?OTHER=1"))
    }

    func testPrefersNqtThenImeiThenSn() {
        XCTAssertEqual(
            PenguinLifeScanQrParser.parse(rawValue: "https://qiekj.com/?SN=s&IMEI=i&NQT=n")?.idType,
            .nqt
        )
        XCTAssertEqual(
            PenguinLifeScanQrParser.parse(rawValue: "https://qiekj.com/?SN=s&IMEI=i")?.idType,
            .imei
        )
        XCTAssertEqual(
            PenguinLifeScanQrParser.parse(rawValue: "https://qiekj.com/?SN=s")?.idType,
            .sn
        )
    }

    func testSkipsBlankHigherPriorityValueAndTrims() {
        let payload = PenguinLifeScanQrParser.parse(rawValue: "  https://qiekj.com/?NQT=%20&IMEI=%20123%20  ")
        XCTAssertEqual(payload, PenguinLifeScanQrPayload(idType: .imei, value: "123"))
    }
}