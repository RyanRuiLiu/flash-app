import XCTest
@testable import Flash

final class PenguinLifeWaterPollTests: XCTestCase {
    private func snapshot(
        status: Int? = nil,
        workStatus: Int? = nil,
        amount: String? = nil,
        identify: String? = nil
    ) -> PenguinLifeWaterSyncSnapshot {
        PenguinLifeWaterSyncSnapshot(
            status: status,
            workStatus: workStatus,
            amount: amount,
            identify: identify
        )
    }

    func testEvaluateNullDataContinuesImmediately() {
        XCTAssertEqual(evaluateWaterSyncPoll(nil), .continueImmediate)
    }

    func testEvaluateDeviceFault() {
        XCTAssertEqual(evaluateWaterSyncPoll(snapshot(status: 6)), .deviceFault)
    }

    func testEvaluateSettleWithChargeReadyToSettle() {
        XCTAssertEqual(
            evaluateWaterSyncPoll(snapshot(status: 3, amount: "0.05", identify: "order-1")),
            .readyToSettle(orderNo: "order-1")
        )
        XCTAssertEqual(
            evaluateWaterSyncPoll(snapshot(status: 5, amount: "0.10", identify: " order-2 ")),
            .readyToSettle(orderNo: "order-2")
        )
    }

    func testEvaluateSettleWithoutChargeUsageEnded() {
        XCTAssertEqual(
            evaluateWaterSyncPoll(snapshot(status: 3, amount: "0", identify: "order-1")),
            .usageEnded
        )
        XCTAssertEqual(
            evaluateWaterSyncPoll(snapshot(status: 5, amount: nil, identify: nil)),
            .usageEnded
        )
        XCTAssertEqual(
            evaluateWaterSyncPoll(snapshot(status: 3, amount: "0.10", identify: "  ")),
            .usageEnded
        )
    }

    func testEvaluateOtherStatusContinuesAfterDelay() {
        XCTAssertEqual(evaluateWaterSyncPoll(snapshot(status: 4)), .continueAfterDelay)
        XCTAssertEqual(evaluateWaterSyncPoll(snapshot(status: nil)), .continueAfterDelay)
    }

    func testPromotionsPointsOnAndOff() {
        XCTAssertEqual(
            buildWaterUnlockPromotionsJson(usePointsInPromotions: true),
            "[{\"promotionType\":\"-6\"},{\"promotionType\":\"-7\"},{\"promotionType\":\"8\"}]"
        )
        XCTAssertEqual(
            buildWaterUnlockPromotionsJson(usePointsInPromotions: false),
            "[{\"promotionType\":\"-6\"},{\"promotionType\":\"-7\"},{\"promotionType\":\"-8\"}]"
        )
    }

    func testMsgSyncSuccessByStateOrCode() {
        XCTAssertTrue(isMsgSyncSuccess(state: "ok", code: nil))
        XCTAssertTrue(isMsgSyncSuccess(state: "OK", code: nil))
        XCTAssertTrue(isMsgSyncSuccess(state: nil, code: "05"))
        XCTAssertFalse(isMsgSyncSuccess(state: "fail", code: "06"))
        XCTAssertFalse(isMsgSyncSuccess(state: nil, code: nil))
    }
}