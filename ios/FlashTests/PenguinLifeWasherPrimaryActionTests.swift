import XCTest
@testable import Flash

final class PenguinLifeWasherPrimaryActionTests: XCTestCase {
    func testLoadingPhaseHasNoButton() {
        let action = penguinLifeWasherPrimaryAction(uiState: PenguinLifeWasherUiState())
        XCTAssertNil(action.label)
        XCTAssertFalse(action.enabled)
        XCTAssertNil(action.action)
    }

    func testSelectingWithEstimatedPriceShowsConfirmLabel() {
        var state = PenguinLifeWasherUiState()
        state.phase = .selecting
        state.canSubmit = true
        state.estimatedPrice = "3.00"
        let action = penguinLifeWasherPrimaryAction(uiState: state)
        XCTAssertEqual(action.label, "确认下单 · ¥3.00")
        XCTAssertEqual(action.action, .confirm)
        XCTAssertTrue(action.enabled)
        XCTAssertFalse(action.loading)
    }

    func testCompareRunningShowsProgressAndPrice() {
        var state = PenguinLifeWasherUiState()
        state.phase = .selecting
        state.canSubmit = true
        state.compareRunning = true
        state.compareIndex = 1
        state.compareTotal = 3
        state.estimatedPrice = "2.50"
        let action = penguinLifeWasherPrimaryAction(uiState: state)
        XCTAssertEqual(action.label, "比价中（1/3） · ¥2.50")
        XCTAssertEqual(action.action, .confirm)
    }

    func testPriceFailedWithoutPriceOffersRetry() {
        var state = PenguinLifeWasherUiState()
        state.phase = .selecting
        state.canSubmit = true
        state.priceFailed = true
        let action = penguinLifeWasherPrimaryAction(uiState: state)
        XCTAssertEqual(action.label, "重新获取价格")
        XCTAssertEqual(action.action, .retryPrice)
        XCTAssertTrue(action.enabled)
    }

    func testPendingOrderShowsContinuePay() {
        var state = PenguinLifeWasherUiState()
        state.phase = .selecting
        state.canSubmit = true
        state.hasPendingOrder = true
        state.estimatedPrice = "4.00"
        let action = penguinLifeWasherPrimaryAction(uiState: state)
        XCTAssertEqual(action.label, "继续支付 · ¥4.00")
        XCTAssertEqual(action.action, .confirm)
    }

    func testBusyPhaseUsesBusyLabelAndDisablesButton() {
        var state = PenguinLifeWasherUiState()
        state.phase = .paying
        state.canSubmit = true
        let action = penguinLifeWasherPrimaryAction(uiState: state)
        XCTAssertEqual(action.label, "处理中…")
        XCTAssertFalse(action.enabled)
        XCTAssertNil(action.action)
    }

    func testSubmittingLabelOverridesConfirmLabel() {
        var state = PenguinLifeWasherUiState()
        state.phase = .selecting
        state.canSubmit = true
        state.submittingLabel = "提交中…"
        let action = penguinLifeWasherPrimaryAction(uiState: state)
        XCTAssertEqual(action.label, "提交中…")
        XCTAssertFalse(action.enabled)
        XCTAssertNil(action.action)
    }
}