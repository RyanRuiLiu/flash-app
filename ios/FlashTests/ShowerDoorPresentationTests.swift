import SwiftUI
import UIKit
import XCTest
@testable import Flash

/// 状态卡纯函数回归测试：内容相位、点击决策、时长与进度、单格视觉与颜色表。
final class ShowerDoorPresentationTests: XCTestCase {
    private func door(
        doorNo: Int = 1,
        state: String = "free",
        certno: String = "",
        openTime: Int64 = 0
    ) -> ShowerDoor {
        ShowerDoor(doorNo: doorNo, state: state, certno: certno, openTime: openTime)
    }

    private func pair(_ studentId: String) -> ShowerCredentialPair {
        ShowerCredentialPair(studentId: studentId, password: "123456")
    }

    // MARK: - 相位

    func testPhase_loadingWhileInFlight() {
        XCTAssertEqual(
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed: false,
                hasCompletedLiveRefresh: false,
                isLiveRefreshInFlight: true,
                deviceOnline: true,
                doors: [door()]
            ),
            .loading
        )
    }

    func testPhase_loadingBeforeFirstSuccessWithoutFailure() {
        XCTAssertTrue(
            ShowerDoorStatePresentation.resolveLoadingActive(
                isLiveRefreshInFlight: false,
                liveRefreshFailed: false,
                hasCompletedLiveRefresh: false
            )
        )
        XCTAssertFalse(
            ShowerDoorStatePresentation.resolveLoadingActive(
                isLiveRefreshInFlight: false,
                liveRefreshFailed: true,
                hasCompletedLiveRefresh: false
            )
        )
        XCTAssertFalse(
            ShowerDoorStatePresentation.resolveLoadingActive(
                isLiveRefreshInFlight: false,
                liveRefreshFailed: false,
                hasCompletedLiveRefresh: true
            )
        )
    }

    func testPhase_failedBeforeGrid() {
        XCTAssertEqual(
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed: true,
                hasCompletedLiveRefresh: true,
                isLiveRefreshInFlight: false,
                deviceOnline: true,
                doors: [door()]
            ),
            .message("加载失败")
        )
    }

    func testPhase_offlineThenEmptyThenGrid() {
        XCTAssertEqual(
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed: false,
                hasCompletedLiveRefresh: true,
                isLiveRefreshInFlight: false,
                deviceOnline: false,
                doors: [door()]
            ),
            .message("设备离线")
        )
        XCTAssertEqual(
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed: false,
                hasCompletedLiveRefresh: true,
                isLiveRefreshInFlight: false,
                deviceOnline: true,
                doors: []
            ),
            .message("暂无喷头")
        )
        XCTAssertEqual(
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed: false,
                hasCompletedLiveRefresh: true,
                isLiveRefreshInFlight: false,
                deviceOnline: true,
                doors: [door()]
            ),
            .grid
        )
    }

    // MARK: - 点击决策

    func testClick_unconfiguredOrOfflineBlocked() {
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: door(),
                doors: [],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: false,
                deviceOnline: true
            ),
            .showUnconfiguredToast
        )
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: door(),
                doors: [],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: false
            ),
            .none
        )
    }

    func testClick_assignFirstFreePairSkippingOccupiedDoors() {
        let occupied = door(doorNo: 1, state: "bathing", certno: "1001")
        let action = ShowerDoorClickActions.resolve(
            door: door(doorNo: 2),
            doors: [occupied],
            busyStudentIds: [],
            pairs: [pair("1001"), pair("1002")],
            isConfigured: true,
            deviceOnline: true
        )
        XCTAssertEqual(action, .assign(pair("1002")))
    }

    func testClick_selectedDoorIsAssignable() {
        let action = ShowerDoorClickActions.resolve(
            door: door(doorNo: 1, state: "selected"),
            doors: [],
            busyStudentIds: [],
            pairs: [pair("1001")],
            isConfigured: true,
            deviceOnline: true
        )
        XCTAssertEqual(action, .assign(pair("1001")))
    }

    func testClick_inFlightAssignmentCountsAsBusy() {
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: door(doorNo: 1),
                doors: [],
                busyStudentIds: ["1001", "1002"],
                pairs: [pair("1001"), pair("1002")],
                isConfigured: true,
                deviceOnline: true
            ),
            .allPairsBusy
        )
    }

    func testClick_allPairsOccupiedByDoorsReportsAllBusy() {
        let occupied = door(doorNo: 1, state: "paused", certno: "1001")
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: door(doorNo: 2),
                doors: [occupied],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: true
            ),
            .allPairsBusy
        )
    }

    func testClick_settleOnlyOwnSession() {
        let mine = door(doorNo: 1, state: "waiting", certno: "1001")
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: mine,
                doors: [mine],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: true
            ),
            .settle(pair("1001"))
        )
        let other = door(doorNo: 1, state: "waiting", certno: "9999")
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: other,
                doors: [other],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: true
            ),
            .release
        )
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: mine,
                doors: [mine],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: false
            ),
            .none
        )
    }

    func testClick_releaseFallbackOnlyPausedOrWaiting() {
        for state in ["paused", "waiting"] {
            let other = door(doorNo: 1, state: state, certno: "9999")
            XCTAssertEqual(
                ShowerDoorClickActions.resolve(
                    door: other,
                    doors: [other],
                    busyStudentIds: [],
                    pairs: [pair("1001")],
                    isConfigured: true,
                    deviceOnline: true
                ),
                .release,
                state
            )
        }
        let bathing = door(doorNo: 1, state: "bathing", certno: "9999")
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: bathing,
                doors: [bathing],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: true
            ),
            .none
        )
        XCTAssertEqual(
            ShowerDoorClickActions.resolve(
                door: bathing,
                doors: [bathing],
                busyStudentIds: [],
                pairs: [pair("1001")],
                isConfigured: true,
                deviceOnline: false
            ),
            .none
        )
    }

    func testClick_nonActionableStatesResolveNone() {
        for state in ["repair", "disabled", "unknown"] {
            XCTAssertEqual(
                ShowerDoorClickActions.resolve(
                    door: door(state: state),
                    doors: [],
                    busyStudentIds: [],
                    pairs: [pair("1001")],
                    isConfigured: true,
                    deviceOnline: true
                ),
                .none
            )
        }
    }

    // MARK: - 时长

    func testDuration_minutesAndSeconds() {
        XCTAssertEqual(ShowerDoorClickActions.formatDuration(totalSeconds: 0), "0秒")
        XCTAssertEqual(ShowerDoorClickActions.formatDuration(totalSeconds: 59), "59秒")
        XCTAssertEqual(ShowerDoorClickActions.formatDuration(totalSeconds: 60), "1分0秒")
        XCTAssertEqual(ShowerDoorClickActions.formatDuration(totalSeconds: 205), "3分25秒")
    }

    func testAssignedDuration_nonNegativeAndActiveOnly() {
        let assigned = door(state: "waiting", openTime: 1_000)
        XCTAssertEqual(ShowerDoorClickActions.assignedDurationSeconds(door: assigned, serverNowSeconds: 1_005), 5)
        XCTAssertEqual(ShowerDoorClickActions.assignedDurationSeconds(door: assigned, serverNowSeconds: 500), 0)
        XCTAssertEqual(
            ShowerDoorClickActions.assignedDurationSeconds(door: door(openTime: 1_000), serverNowSeconds: 1_005),
            0
        )
        XCTAssertEqual(
            ShowerDoorClickActions.assignedDurationSeconds(
                door: door(state: "bathing", openTime: 0),
                serverNowSeconds: 1_005
            ),
            0
        )
        XCTAssertTrue(ShowerDoorClickActions.showAssignedDuration(state: "waiting"))
        XCTAssertTrue(ShowerDoorClickActions.showAssignedDuration(state: "bathing"))
        XCTAssertTrue(ShowerDoorClickActions.showAssignedDuration(state: "paused"))
        XCTAssertFalse(ShowerDoorClickActions.showAssignedDuration(state: "free"))
    }

    // MARK: - 进度与状态文案

    func testProgressFraction_capsAtTwentyMinutes() {
        XCTAssertEqual(ShowerDoorStatePresentation.displayCapSeconds, 1200)
        let waiting = door(state: "waiting", openTime: 1_000)
        XCTAssertEqual(
            ShowerDoorStatePresentation.progressFraction(door: waiting, serverNowSeconds: 1_600),
            0.5,
            accuracy: 0.000_001
        )
        XCTAssertEqual(
            ShowerDoorStatePresentation.progressFraction(door: waiting, serverNowSeconds: 5_000),
            1.0,
            accuracy: 0.000_001
        )
        XCTAssertEqual(
            ShowerDoorStatePresentation.progressFraction(door: waiting, serverNowSeconds: 500),
            0.0,
            accuracy: 0.000_001
        )
        XCTAssertEqual(
            ShowerDoorStatePresentation.progressFraction(
                door: door(state: "free", openTime: 1_000),
                serverNowSeconds: 1_600
            ),
            0.0,
            accuracy: 0.000_001
        )
    }

    func testLegend_coversKnownStatesAndFallsBack() {
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "free"), "空闲")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "selected"), "已选")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "waiting"), "待开")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "bathing"), "淋浴")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "paused"), "暂停")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "repair"), "维修")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "disabled"), "停用")
        XCTAssertEqual(ShowerDoorStatePresentation.legendLabel(state: "unknown-state"), "unknown-state")
    }

    // MARK: - 单格视觉

    func testResolveCell_mineWithDurationAndProgress() {
        let mine = door(doorNo: 3, state: "waiting", certno: "1001", openTime: 1_000)
        let visual = ShowerDoorCellPresentation.resolveCell(
            door: mine,
            serverNowSeconds: 1_125,
            credentialPairs: [pair("1001")],
            pendingDoorNos: [],
            waterPendingDoorNos: [],
            waterBoardStatuses: [3: 0x01],
            stateColor: ShowerDoorStateColors.dynamicColor(state: mine.state)
        )
        XCTAssertTrue(visual.isMine)
        XCTAssertFalse(visual.showWaterStroke)
        XCTAssertFalse(visual.showIndeterminate)
        XCTAssertTrue(visual.clickEnabled)
        XCTAssertEqual(visual.legendLabel, "待开")
        XCTAssertEqual(visual.assignedDuration, 125)
        XCTAssertEqual(visual.progress, 125.0 / 1200.0, accuracy: 0.000_001)
        XCTAssertEqual(visual.contentDescription, "3号，待开，分配2分5秒")
    }

    func testResolveCell_waterStrokeOnlyForAuthorizedFreeNonMineDoor() {
        let free = door(doorNo: 4, state: "free", certno: "")
        let authorized = ShowerDoorCellPresentation.resolveCell(
            door: free,
            serverNowSeconds: 1_000,
            credentialPairs: [pair("1001")],
            pendingDoorNos: [],
            waterPendingDoorNos: [],
            waterBoardStatuses: [4: 0x03],
            stateColor: ShowerDoorStateColors.dynamicColor(state: free.state)
        )
        XCTAssertFalse(authorized.isMine)
        XCTAssertTrue(authorized.showWaterStroke)
        XCTAssertEqual(authorized.contentDescription, "4号，空闲")

        let notAuthorized = ShowerDoorCellPresentation.resolveCell(
            door: free,
            serverNowSeconds: 1_000,
            credentialPairs: [pair("1001")],
            pendingDoorNos: [],
            waterPendingDoorNos: [],
            waterBoardStatuses: [4: 0x02],
            stateColor: ShowerDoorStateColors.dynamicColor(state: free.state)
        )
        XCTAssertFalse(notAuthorized.showWaterStroke)

        let occupied = door(doorNo: 4, state: "waiting", certno: "9999")
        let suppressedOnOccupied = ShowerDoorCellPresentation.resolveCell(
            door: occupied,
            serverNowSeconds: 1_000,
            credentialPairs: [pair("1001")],
            pendingDoorNos: [],
            waterPendingDoorNos: [],
            waterBoardStatuses: [4: 0x01],
            stateColor: ShowerDoorStateColors.dynamicColor(state: occupied.state)
        )
        XCTAssertFalse(suppressedOnOccupied.showWaterStroke)
    }

    func testResolveCell_pendingStateSpinDisablesClickAndAddsSuffix() {
        let free = door(doorNo: 5, state: "free")
        let pending = ShowerDoorCellPresentation.resolveCell(
            door: free,
            serverNowSeconds: 1_000,
            credentialPairs: [pair("1001")],
            pendingDoorNos: [5],
            waterPendingDoorNos: [],
            waterBoardStatuses: [:],
            stateColor: ShowerDoorStateColors.dynamicColor(state: free.state)
        )
        XCTAssertTrue(pending.showIndeterminate)
        XCTAssertFalse(pending.clickEnabled)
        XCTAssertEqual(pending.contentDescription, "5号，空闲，正在处理")

        let waterPending = ShowerDoorCellPresentation.resolveCell(
            door: free,
            serverNowSeconds: 1_000,
            credentialPairs: [pair("1001")],
            pendingDoorNos: [],
            waterPendingDoorNos: [5],
            waterBoardStatuses: [:],
            stateColor: ShowerDoorStateColors.dynamicColor(state: free.state)
        )
        XCTAssertTrue(waterPending.showIndeterminate)
        XCTAssertFalse(waterPending.clickEnabled)
        XCTAssertTrue(waterPending.contentDescription.hasSuffix("，正在处理"))
    }

    // MARK: - 颜色表

    private func components(_ color: Color, style: UIUserInterfaceStyle? = nil) -> (CGFloat, CGFloat, CGFloat) {
        var ui = UIColor(color)
        if let style {
            ui = ui.resolvedColor(with: UITraitCollection(userInterfaceStyle: style))
        }
        var red: CGFloat = 0
        var green: CGFloat = 0
        var blue: CGFloat = 0
        var alpha: CGFloat = 0
        ui.getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        return (red, green, blue)
    }

    private func assertRGB(
        _ color: Color,
        _ rgb: UInt32,
        style: UIUserInterfaceStyle? = nil,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        let (red, green, blue) = components(color, style: style)
        XCTAssertEqual(red, CGFloat((rgb >> 16) & 0xFF) / 255.0, accuracy: 0.002, file: file, line: line)
        XCTAssertEqual(green, CGFloat((rgb >> 8) & 0xFF) / 255.0, accuracy: 0.002, file: file, line: line)
        XCTAssertEqual(blue, CGFloat(rgb & 0xFF) / 255.0, accuracy: 0.002, file: file, line: line)
    }

    func testStateColors_lightAndDarkTables() {
        assertRGB(ShowerDoorStateColors.color(state: "free", darkTheme: false), 0x16A34A)
        assertRGB(ShowerDoorStateColors.color(state: "selected", darkTheme: false), 0x9333EA)
        assertRGB(ShowerDoorStateColors.color(state: "waiting", darkTheme: false), 0x2563EB)
        assertRGB(ShowerDoorStateColors.color(state: "bathing", darkTheme: false), 0xDA7D06)
        assertRGB(ShowerDoorStateColors.color(state: "paused", darkTheme: false), 0xEA580C)
        assertRGB(ShowerDoorStateColors.color(state: "repair", darkTheme: false), 0x6B7280)
        assertRGB(ShowerDoorStateColors.color(state: "disabled", darkTheme: false), 0x6B7280)
        assertRGB(ShowerDoorStateColors.color(state: "mystery", darkTheme: false), 0x6B7280)

        assertRGB(ShowerDoorStateColors.color(state: "free", darkTheme: true), 0x4ADE80)
        assertRGB(ShowerDoorStateColors.color(state: "selected", darkTheme: true), 0xC084FC)
        assertRGB(ShowerDoorStateColors.color(state: "waiting", darkTheme: true), 0x60A5FA)
        assertRGB(ShowerDoorStateColors.color(state: "bathing", darkTheme: true), 0xFBC122)
        assertRGB(ShowerDoorStateColors.color(state: "paused", darkTheme: true), 0xFB923C)
        assertRGB(ShowerDoorStateColors.color(state: "disabled", darkTheme: true), 0x9CA3AF)
        assertRGB(ShowerDoorStateColors.color(state: "mystery", darkTheme: true), 0x9CA3AF)
    }

    func testDynamicColors_resolvePerSystemStyle() {
        assertRGB(ShowerDoorStateColors.dynamicColor(state: "free"), 0x16A34A, style: .light)
        assertRGB(ShowerDoorStateColors.dynamicColor(state: "free"), 0x4ADE80, style: .dark)
        assertRGB(ShowerDoorStateColors.tertiary, 0x3F3F46, style: .light)
        assertRGB(ShowerDoorStateColors.tertiary, 0xD4D4D8, style: .dark)
    }
}