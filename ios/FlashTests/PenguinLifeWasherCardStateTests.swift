import XCTest
@testable import Flash

final class PenguinLifeWasherCardStateTests: XCTestCase {
    private func entry(label: String, imei: String?, categoryCode: String?) -> PenguinLifeWasherStatusEntry {
        PenguinLifeWasherStatusEntry(label: label, imei: imei, categoryCode: categoryCode, deviceErrorCode: nil)
    }

    private func runningOrder(
        completeTimeEpochMs: Int64?,
        faultText: String? = nil
    ) -> PenguinLifeWasherRunningOrder {
        PenguinLifeWasherRunningOrder(
            goodsId: "1101169505",
            orderNo: "O1",
            orderId: "ID1",
            completeTimeEpochMs: completeTimeEpochMs,
            faultText: faultText,
            machineFunctionName: nil,
            markMinutes: nil,
            payPrice: nil
        )
    }

    func testMissingEntryShowsDashWithNoAction() {
        let state = penguinLifeWasherCardState(
            entry: nil, runningOrder: nil, isLoggedIn: true, nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "—", action: .none))
    }

    func testNonWasherCategoryShowsEntryLabel() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "空闲", imei: "1", categoryCode: "04"),
            runningOrder: nil,
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "空闲", action: .none))
    }

    func testIdleWhenLoggedOutShowsNotLoggedIn() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "空闲", imei: "1", categoryCode: "00"),
            runningOrder: nil,
            isLoggedIn: false,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "未登录", action: .none))
    }

    func testIdleWithImeiOpensDevice() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "空闲", imei: "1001", categoryCode: "00"),
            runningOrder: nil,
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "空闲", action: .openDevice))
    }

    func testIdleWithoutImeiReportsMissingImei() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "空闲", imei: "  ", categoryCode: "00"),
            runningOrder: nil,
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(
            state,
            PenguinLifeWasherCardState(valueText: "空闲", action: .message("无法获取设备编号"))
        )
    }

    func testRunningOrderShowsFaultTextFirst() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "使用中", imei: "1001", categoryCode: "00"),
            runningOrder: runningOrder(completeTimeEpochMs: 200_000, faultText: "门锁异常"),
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "门锁异常", action: .none))
    }

    func testRunningOrderShowsRemainingText() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "使用中", imei: "1001", categoryCode: "00"),
            runningOrder: runningOrder(completeTimeEpochMs: 1_000 + 61_000),
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "01:01", action: .none))
    }

    func testRunningOrderWithoutCompleteTimeShowsInUse() {
        let state = penguinLifeWasherCardState(
            entry: entry(label: "使用中", imei: "1001", categoryCode: "00"),
            runningOrder: runningOrder(completeTimeEpochMs: nil),
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "使用中", action: .none))
    }

    func testRunningOrderWithoutEntryStillShowsRemainingText() {
        let state = penguinLifeWasherCardState(
            entry: nil,
            runningOrder: runningOrder(completeTimeEpochMs: 1_000 + 61_000),
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "01:01", action: .none))
    }

    func testRunningOrderBlankFaultFallsBackToRemainingText() {
        let state = penguinLifeWasherCardState(
            entry: nil,
            runningOrder: runningOrder(completeTimeEpochMs: 1_000 + 61_000, faultText: "  "),
            isLoggedIn: true,
            nowEpochMs: 1_000
        )
        XCTAssertEqual(state, PenguinLifeWasherCardState(valueText: "01:01", action: .none))
    }
}