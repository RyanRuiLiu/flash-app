import XCTest
@testable import Flash

final class PenguinLifeWasherTimeTests: XCTestCase {
    func testRemainingTextFormatsMinutesAndSeconds() {
        XCTAssertEqual(
            penguinLifeWasherRemainingText(completeTimeEpochMs: 1_000_000 + 125_000, nowEpochMs: 1_000_000),
            "02:05"
        )
        XCTAssertEqual(
            penguinLifeWasherRemainingText(completeTimeEpochMs: 1_000_000 + 59_999, nowEpochMs: 1_000_000),
            "00:59"
        )
    }

    func testRemainingTextClampsExpiredAndHandlesNil() {
        XCTAssertEqual(
            penguinLifeWasherRemainingText(completeTimeEpochMs: 999_000, nowEpochMs: 1_000_000),
            "00:00"
        )
        XCTAssertNil(penguinLifeWasherRemainingText(completeTimeEpochMs: nil, nowEpochMs: 1_000_000))
    }

    func testParseCompleteTimeRejectsBlankAndInvalid() {
        XCTAssertNil(penguinLifeWasherParseCompleteTime(nil))
        XCTAssertNil(penguinLifeWasherParseCompleteTime(""))
        XCTAssertNil(penguinLifeWasherParseCompleteTime("not-a-time"))
    }

    func testParseCompleteTimeRoundTripsToSameSecond() {
        let raw = "2026-12-19 10:20:30"
        guard let epochMs = penguinLifeWasherParseCompleteTime("  \(raw) ") else {
            return XCTFail("expected parse success")
        }
        XCTAssertEqual(epochMs % 1000, 0)
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
        formatter.timeZone = TimeZone.current
        let date = Date(timeIntervalSince1970: TimeInterval(epochMs) / 1000)
        XCTAssertEqual(formatter.string(from: date), raw)
    }
}