import XCTest
@testable import Flash

/// WSS 映射、增量消息处理与实时状态发布回归。
final class ShowerLiveTests: XCTestCase {
    private func object(_ raw: String) -> [String: Any] {
        ShowerLiveMapping.parseObject(raw) ?? [:]
    }

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    // MARK: - 映射纯函数

    func testParseObject_invalidJsonReturnsNil() {
        XCTAssertNil(ShowerLiveMapping.parseObject("not-json"))
        XCTAssertEqual(ShowerLiveMapping.messageType(object(#"{"type":"door.update"}"#)), "door.update")
        XCTAssertEqual(ShowerLiveMapping.messageType(object("{}")), "")
    }

    func testCalibrateClockSkew_clientMinusServer() {
        let message = object(#"{"payload":{"at":"2026-11-21T08:00:00Z"}}"#)
        let serverEpoch = ISO8601DateFormatter().date(from: "2026-11-21T08:00:00Z")!
            .timeIntervalSince1970
        let plus = ShowerLiveMapping.calibrateClockSkew(message, clientNowSeconds: Double(serverEpoch) + 5.0)
        XCTAssertEqual(plus ?? 0, 5.0, accuracy: 0.000_001)
        let minus = ShowerLiveMapping.calibrateClockSkew(message, clientNowSeconds: Double(serverEpoch) - 3.0)
        XCTAssertEqual(minus ?? 0, -3.0, accuracy: 0.000_001)
    }

    func testCalibrateClockSkew_missingOrBadAtReturnsNil() {
        XCTAssertNil(ShowerLiveMapping.calibrateClockSkew(object("{}"), clientNowSeconds: 0))
        let bad = object(#"{"payload":{"at":"not-a-time"}}"#)
        XCTAssertNil(ShowerLiveMapping.calibrateClockSkew(bad, clientNowSeconds: 0))
    }

    func testRfc3339ToEpochSeconds_plainAndFractional() {
        let plain = ShowerLiveMapping.rfc3339ToEpochSeconds("2026-11-21T08:00:00Z")
        let fractional = ShowerLiveMapping.rfc3339ToEpochSeconds("2026-11-21T08:00:00.900Z")
        XCTAssertNotNil(plain)
        XCTAssertEqual(plain, fractional)
        XCTAssertNil(ShowerLiveMapping.rfc3339ToEpochSeconds(nil))
        XCTAssertNil(ShowerLiveMapping.rfc3339ToEpochSeconds(""))
        XCTAssertNil(ShowerLiveMapping.rfc3339ToEpochSeconds("bad"))
    }

    func testParseDoorUpdate_parsesFieldsSortsAndDropsMissingDoorNo() {
        let message = object(
            """
            {"type":"door.update","payload":{"doors":[
              {"door_no":4},
              {"door_no":3,"state":"bathing","cert_no":"1001","open_time":"2026-11-21T08:00:00Z"},
              {"state":"bathing"}
            ]}}
            """
        )
        let doors = ShowerLiveMapping.parseDoorUpdate(message)
        XCTAssertEqual(doors?.map { $0.doorNo }, [3, 4])
        XCTAssertEqual(doors?[0].state, "bathing")
        XCTAssertEqual(doors?[0].certno, "1001")
        XCTAssertGreaterThan(doors?[0].openTime ?? 0, 0)
        XCTAssertEqual(doors?[1].state, "free")
        XCTAssertEqual(doors?[1].certno, "")
        XCTAssertEqual(ShowerLiveMapping.parseDoors(nil), [])
        XCTAssertNil(ShowerLiveMapping.parseDoorUpdate(object(#"{"type":"door.update"}"#)))
        XCTAssertNil(ShowerLiveMapping.parseDoorUpdate(object(#"{"type":"door.update","payload":{}}"#)))
        XCTAssertEqual(
            ShowerLiveMapping.parseDoorUpdate(object(#"{"type":"door.update","payload":{"doors":[]}}"#)),
            []
        )
    }

    func testParseDeviceUpdateOnline_flagsAndMissing() {
        XCTAssertEqual(
            ShowerLiveMapping.parseDeviceUpdateOnline(
                object(#"{"type":"device.update","payload":{"online":false}}"#)
            ),
            false
        )
        XCTAssertEqual(
            ShowerLiveMapping.parseDeviceUpdateOnline(
                object(#"{"type":"device.update","payload":{"online":true}}"#)
            ),
            true
        )
        XCTAssertNil(ShowerLiveMapping.parseDeviceUpdateOnline(object(#"{"type":"device.update"}"#)))
        XCTAssertNil(
            ShowerLiveMapping.parseDeviceUpdateOnline(
                object(#"{"type":"device.update","payload":{}}"#)
            )
        )
    }

    func testParseDeviceOnline_matchesDeviceIdAndStopsAtFirstMatch() {
        let raw = """
        [
          {"device_id":"other","online":true},
          {"device_id":"1c94310a536777d6","online":false}
        ]
        """
        XCTAssertEqual(ShowerLiveMapping.parseDeviceOnline(raw, deviceId: "1c94310a536777d6"), false)

        let missingOnline = """
        [
          {"device_id":"1c94310a536777d6"},
          {"device_id":"1c94310a536777d6","online":true}
        ]
        """
        XCTAssertNil(ShowerLiveMapping.parseDeviceOnline(missingOnline, deviceId: "1c94310a536777d6"))
        XCTAssertNil(
            ShowerLiveMapping.parseDeviceOnline(
                #"[{"device_id":"other","online":true}]"#,
                deviceId: "1c94310a536777d6"
            )
        )
        XCTAssertNil(ShowerLiveMapping.parseDeviceOnline("not-json", deviceId: "1c94310a536777d6"))
        XCTAssertNil(ShowerLiveMapping.parseDeviceOnline("{}", deviceId: "1c94310a536777d6"))
    }

    func testParseDoorsResponse_parsesArrayOrReturnsEmpty() {
        let raw = #"[{"door_no":2,"state":"waiting","cert_no":"1001"},{"door_no":1,"state":"free"}]"#
        let doors = ShowerLiveMapping.parseDoorsResponse(raw)
        XCTAssertEqual(doors.map { $0.doorNo }, [1, 2])
        XCTAssertEqual(doors[1].state, "waiting")
        XCTAssertEqual(doors[1].certno, "1001")
        XCTAssertEqual(ShowerLiveMapping.parseDoorsResponse("not-json"), [])
        XCTAssertEqual(ShowerLiveMapping.parseDoorsResponse("{}"), [])
    }

    // MARK: - 状态存储

    func testLiveStateStore_publishesSnapshotAndRefreshOutcome() {
        let store = ShowerLiveStateStore()
        let doors = [ShowerDoor(doorNo: 1, state: "free")]
        store.publishLiveState(
            isSocketConnected: true,
            deviceOnline: true,
            doors: doors,
            clockSkewSeconds: 2.5,
            hasCompletedLiveRefresh: true
        )
        XCTAssertTrue(store.liveState.value.isSocketConnected)
        XCTAssertTrue(store.liveState.value.deviceOnline)
        XCTAssertEqual(store.liveState.value.doors, doors)
        XCTAssertEqual(store.liveState.value.clockSkewSeconds, 2.5)
        XCTAssertTrue(store.liveState.value.hasCompletedLiveRefresh)

        store.beginLiveRefresh()
        XCTAssertTrue(store.liveState.value.isLiveRefreshInFlight)
        XCTAssertFalse(store.liveState.value.liveRefreshFailed)
        store.update { current in
            var next = current
            next.liveRefreshFailed = true
            return next
        }
        XCTAssertTrue(store.liveState.value.liveRefreshFailed)
        store.endLiveRefresh()
        XCTAssertFalse(store.liveState.value.isLiveRefreshInFlight)
    }

    // MARK: - 增量消息

    func testHandleMessage_doorUpdatePublishesDoorsAndCalibratesClock() async {
        let harness = ShowerRepositoryHarness()
        let serverEpoch = ISO8601DateFormatter().date(from: "2026-11-21T08:00:00Z")!
            .timeIntervalSince1970
        let message = """
        {"type":"door.update","payload":{"at":"2026-11-21T08:00:00Z","doors":[
          {"door_no":2,"state":"waiting","cert_no":"1001","open_time":"2026-11-21T08:00:00Z"},
          {"door_no":1,"state":"free"}
        ]}}
        """

        harness.liveDataSource.handleMessage(message)

        let store = harness.liveStateStore
        XCTAssertTrue(store.liveState.value.hasCompletedLiveRefresh)
        XCTAssertTrue(store.liveState.value.isSocketConnected)
        XCTAssertFalse(store.liveState.value.liveRefreshFailed)
        XCTAssertEqual(store.liveState.value.doors.map { $0.doorNo }, [1, 2])
        XCTAssertEqual(store.liveState.value.doors[1].state, "waiting")
        XCTAssertEqual(store.liveState.value.doors[1].certno, "1001")
        let expectedSkew = Date().timeIntervalSince1970 - Double(serverEpoch)
        XCTAssertEqual(store.liveState.value.clockSkewSeconds, expectedSkew, accuracy: 5.0)

        let skewAfterFirst = store.liveState.value.clockSkewSeconds
        harness.liveDataSource.handleMessage(
            #"{"type":"door.update","payload":{"doors":[{"door_no":1,"state":"selected"}]}}"#
        )
        XCTAssertEqual(store.liveState.value.doors.map { $0.doorNo }, [1])
        XCTAssertEqual(store.liveState.value.doors[0].state, "selected")
        XCTAssertEqual(store.liveState.value.clockSkewSeconds, skewAfterFirst, accuracy: 0.000_001)

        // 缺少 doors 字段的 door.update 不清空现有喷头列表。
        harness.liveDataSource.handleMessage(
            #"{"type":"door.update","payload":{"at":"2026-11-21T08:00:00Z"}}"#
        )
        XCTAssertEqual(store.liveState.value.doors.map { $0.doorNo }, [1])
        XCTAssertEqual(store.liveState.value.doors[0].state, "selected")
    }

    func testHandleMessage_deviceUpdateOfflineClearsDoors_andMissingOnlineIgnored() async {
        let harness = ShowerRepositoryHarness()
        harness.liveDataSource.handleMessage(
            #"{"type":"door.update","payload":{"doors":[{"door_no":1,"state":"free"}]}}"#
        )
        harness.liveDataSource.handleMessage(
            #"{"type":"device.update","payload":{"online":true}}"#
        )
        XCTAssertTrue(harness.liveStateStore.liveState.value.deviceOnline)
        XCTAssertEqual(harness.liveStateStore.liveState.value.doors.count, 1)

        // online 缺失的 device.update 不改写设备在线或喷头。
        harness.liveDataSource.handleMessage(#"{"type":"device.update","payload":{}}"#)
        XCTAssertTrue(harness.liveStateStore.liveState.value.deviceOnline)
        XCTAssertEqual(harness.liveStateStore.liveState.value.doors.count, 1)

        harness.liveDataSource.handleMessage(
            #"{"type":"device.update","payload":{"online":false}}"#
        )
        XCTAssertFalse(harness.liveStateStore.liveState.value.deviceOnline)
        XCTAssertTrue(harness.liveStateStore.liveState.value.doors.isEmpty)
    }

    func testHandleMessage_unknownTypeOrInvalidJsonIsIgnored() async {
        let harness = ShowerRepositoryHarness()
        harness.liveDataSource.handleMessage("not-json")
        harness.liveDataSource.handleMessage(#"{"type":"heartbeat","payload":{}}"#)
        XCTAssertFalse(harness.liveStateStore.liveState.value.hasCompletedLiveRefresh)
        XCTAssertTrue(harness.liveStateStore.liveState.value.doors.isEmpty)
        XCTAssertFalse(harness.liveStateStore.liveState.value.isSocketConnected)
    }

    @MainActor
    func testHandleMessage_deviceRecoveredWithEmptyDoorsReconcilesSnapshot() async {
        let harness = ShowerRepositoryHarness()
        harness.liveDataSource.setPolicyShouldConnect(true)
        harness.liveDataSource.handleMessage(
            #"{"type":"door.update","payload":{"doors":[{"door_no":1,"state":"free"}]}}"#
        )
        harness.liveDataSource.handleMessage(
            #"{"type":"device.update","payload":{"online":false}}"#
        )
        XCTAssertTrue(harness.liveStateStore.liveState.value.hasCompletedLiveRefresh)
        XCTAssertTrue(harness.liveStateStore.liveState.value.doors.isEmpty)

        StubURLProtocol.reset()
        StubURLProtocol.enqueue(
            path: "/api/v1/devices",
            body: #"[{"device_id":"1c94310a536777d6","online":true}]"#
        )
        StubURLProtocol.enqueue(
            path: "/api/v1/doors",
            body: #"[{"door_no":2,"state":"free"}]"#
        )
        harness.liveDataSource.handleMessage(
            #"{"type":"device.update","payload":{"online":true}}"#
        )

        let updated = await showerWaitUntil {
            harness.liveStateStore.liveState.value.doors.map { $0.doorNo } == [2]
                && harness.liveStateStore.liveState.value.deviceOnline
        }
        XCTAssertTrue(updated)
        XCTAssertEqual(
            StubURLProtocol.requests.compactMap { $0.url?.path }.sorted(),
            ["/api/v1/devices", "/api/v1/doors"]
        )
    }

    func testReconcileSnapshot_whenNotConnectedPolicyReturnsSuccessWithoutNetwork() async {
        let harness = ShowerRepositoryHarness()
        let result = await harness.repository.reconcileLiveState()
        guard case .success = result else {
            XCTFail("expected success")
            return
        }
        XCTAssertTrue(StubURLProtocol.requests.isEmpty)
    }

    func testBeginForceReconnect_whenUnavailable_failsWaiterAndMarksSnapshotFailed() async {
        let harness = ShowerRepositoryHarness()
        let waiter = harness.liveDataSource.beginForceReconnect()
        let result = await waiter.wait()
        guard case .failure(let error) = result else {
            XCTFail("expected failure")
            return
        }
        XCTAssertEqual((error as? ShowerBusinessError)?.message, "不应连接")
        let state = harness.liveStateStore.liveState.value
        XCTAssertFalse(state.isSocketConnected)
        XCTAssertFalse(state.hasCompletedLiveRefresh)
        XCTAssertTrue(state.liveRefreshFailed)
    }

    func testHandleMessage_staleGeneration_doesNotFinalizeBootstrap() async {
        let harness = ShowerRepositoryHarness()
        let waiter = harness.liveDataSource.beginForceReconnect()
        _ = await waiter.wait()
        harness.liveDataSource.handleMessage(
            #"{"type":"door.update","payload":{"doors":[{"door_no":1,"state":"free"}]}}"#,
            gen: 0
        )
        let state = harness.liveStateStore.liveState.value
        XCTAssertFalse(state.hasCompletedLiveRefresh)
        XCTAssertFalse(state.isSocketConnected)
        XCTAssertTrue(state.doors.isEmpty)
    }

    func testSetPolicyDisconnected_publishesDisconnectedSnapshotAtomically() async {
        let harness = ShowerRepositoryHarness()
        harness.liveDataSource.handleMessage(
            #"{"type":"door.update","payload":{"doors":[{"door_no":1,"state":"free"}]}}"#
        )
        XCTAssertTrue(harness.liveStateStore.liveState.value.hasCompletedLiveRefresh)

        harness.liveDataSource.setPolicyShouldConnect(false)

        let state = harness.liveStateStore.liveState.value
        XCTAssertFalse(state.isSocketConnected)
        XCTAssertFalse(state.deviceOnline)
        XCTAssertTrue(state.doors.isEmpty)
        XCTAssertFalse(state.hasCompletedLiveRefresh)
    }
}
