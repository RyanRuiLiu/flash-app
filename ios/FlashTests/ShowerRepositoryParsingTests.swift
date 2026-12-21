import XCTest
@testable import Flash

/// 浴室仓库解析回归测试：water/status 多板聚合、缺字段失败、命令文案归一与水控鉴权。
final class ShowerRepositoryParsingTests: XCTestCase {
    private func makeHarness() -> ShowerRepositoryHarness {
        let harness = ShowerRepositoryHarness()
        harness.signIn()
        return harness
    }

    private func jsonBody(_ request: URLRequest) -> [String: Any] {
        guard let data = request.httpBody,
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return [:]
        }
        return object
    }

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    func testWaterDoorStatuses_aggregatesBoardsAndSkipsIncompleteDoors() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            """
            {"status":"ok","data":{"boards":[
              {"doors":[
                {"door_no":1,"status":1},
                {"door_no":2,"status":3},
                {"status":5}
              ]},
              {"doors":[{"door_no":5,"status":0}]}
            ]}}
            """
        )
        let statuses = try await harness.repository.waterDoorStatuses()
        XCTAssertEqual(statuses, [1: 1, 2: 3, 5: 0])
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "GET")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/1c94310a536777d6/water")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer test-token")
    }

    func testWaterDoorStatuses_missingDataOrBoardsFails_emptyBoardsSucceed() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(#"{"status":"ok","data":{}}"#)
        do {
            _ = try await harness.repository.waterDoorStatuses()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "water/status 缺少 boards")
        }

        StubURLProtocol.enqueue(#"{"status":"ok"}"#)
        do {
            _ = try await harness.repository.waterDoorStatuses()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "water/status 缺少 data")
        }

        StubURLProtocol.enqueue(#"{"status":"ok","data":{"boards":[]}}"#)
        let empty = try await harness.repository.waterDoorStatuses()
        XCTAssertTrue(empty.isEmpty)
    }

    func testWaterDoorStatuses_invalidJsonFails() async {
        let harness = makeHarness()
        StubURLProtocol.enqueue("not-json")
        do {
            _ = try await harness.repository.waterDoorStatuses()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "water/status 响应解析失败")
        }
    }

    func testAssignDoor_normalizesServerMessageAndSendsTrimmedCertNo() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":"ok","terminal_message":"分配\n成功，  请知悉"}"#
        )
        let message = try await harness.repository.assignDoor(
            doorId: 1,
            pair: ShowerCredentialPair(studentId: " 1001 ", password: "123456")
        )
        XCTAssertEqual(message, "分配 成功， 请知悉")
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/1c94310a536777d6/assign")
        XCTAssertTrue(request.value(forHTTPHeaderField: "Content-Type")?.hasPrefix("application/json") == true)
        let body = jsonBody(request)
        XCTAssertEqual(body["door_no"] as? Int, 1)
        XCTAssertEqual(body["cert_no"] as? String, "1001")
        XCTAssertEqual(body["password"] as? String, "123456")
    }

    func testAssignDoor_failedEnvelopeCarriesServerMessage() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":"failed","reason_code":"E1","terminal_message":"账号占用"}"#
        )
        let message = try await harness.repository.assignDoor(
            doorId: 1,
            pair: ShowerCredentialPair(studentId: "1001", password: "123456")
        )
        XCTAssertEqual(message, "账号占用")
    }

    func testAssignDoor_emptyTerminalMessageReturnsEmptyForCoordinatorFallback() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(#"{"status":"ok"}"#)
        let message = try await harness.repository.assignDoor(
            doorId: 1,
            pair: ShowerCredentialPair(studentId: "1001", password: "123456")
        )
        XCTAssertEqual(message, "")
    }

    func testAssignDoor_httpProblemDetailThrowsReadableError() async {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":409,"title":"conflict","detail":"账号占用"}"#,
            statusCode: 409
        )
        do {
            _ = try await harness.repository.assignDoor(
                doorId: 1,
                pair: ShowerCredentialPair(studentId: "1001", password: "123456")
            )
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "账号占用")
        }
    }

    func testSettleDoor_normalizesMessageAndSendsCertNo() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":"ok","terminal_message":"结算\n完成"}"#
        )
        let message = try await harness.repository.settleDoor(
            pair: ShowerCredentialPair(studentId: " 1001 ", password: "123456")
        )
        XCTAssertEqual(message, "结算 完成")
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/1c94310a536777d6/settle")
        let body = jsonBody(request)
        XCTAssertEqual(body["cert_no"] as? String, "1001")
        XCTAssertEqual(body["password"] as? String, "123456")
        XCTAssertNil(body["door_no"])
    }

    func testReleaseDoor_postsDoorNoOnlyAndNormalizesMessage() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":"ok","terminal_message":"已释放\n喷头 1"}"#
        )
        let message = try await harness.repository.releaseDoor(doorNo: 1)
        XCTAssertEqual(message, "已释放 喷头 1")
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/1c94310a536777d6/release")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer test-token")
        XCTAssertTrue(request.value(forHTTPHeaderField: "Content-Type")?.hasPrefix("application/json") == true)
        let body = jsonBody(request)
        XCTAssertEqual(body.keys.sorted(), ["door_no"])
        XCTAssertEqual(body["door_no"] as? Int, 1)
    }

    func testReleaseDoor_failedEnvelopeCarriesServerMessage() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":"failed","reason_code":"session.release_timeout","terminal_message":"设备未在时限内确认释放"}"#
        )
        let message = try await harness.repository.releaseDoor(doorNo: 1)
        XCTAssertEqual(message, "设备未在时限内确认释放")
    }

    func testWaterOpen_postsDoorNoEmptyEnvelopeAccepted() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(#"{"status":"ok"}"#)
        try await harness.repository.waterOpen(doorNo: 3)
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/1c94310a536777d6/water/open")
        XCTAssertEqual(jsonBody(request)["door_no"] as? Int, 3)
    }

    func testWaterOpen_failureUsesTerminalMessageThenReasonCode() async {
        let harness = makeHarness()
        StubURLProtocol.enqueue(#"{"status":"failed","reason_code":"E2","terminal_message":"水控离线"}"#)
        do {
            try await harness.repository.waterOpen(doorNo: 3)
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "水控离线")
        }

        StubURLProtocol.enqueue(#"{"status":"failed","reason_code":"E2","terminal_message":"  "}"#)
        do {
            try await harness.repository.waterOpen(doorNo: 3)
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "E2")
        }
    }

    func testWaterClose_failureThrowsAndSuccessPostsToClosePath() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(#"{"status":"failed","reason_code":"E3","terminal_message":"未授权"}"#)
        do {
            try await harness.repository.waterClose(doorNo: 2)
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "未授权")
        }

        StubURLProtocol.enqueue(#"{"status":"ok","terminal_message":"已关闭"}"#)
        try await harness.repository.waterClose(doorNo: 2)
        let request = try XCTUnwrap(StubURLProtocol.requests.last)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/1c94310a536777d6/water/close")
        XCTAssertEqual(jsonBody(request)["door_no"] as? Int, 2)
    }

    func testSaveCredentials_updatesRepositoryCredentials() async throws {
        let harness = makeHarness()
        let credentials = ShowerCredentials(
            pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")]
        )
        try await harness.repository.saveCredentials(credentials)
        XCTAssertEqual(harness.repository.credentials.value, credentials)
        XCTAssertTrue(StubURLProtocol.requests.isEmpty)
    }

    func testLiveSessionControl_delegatesToLiveDataSourceAndStateStore() {
        let harness = makeHarness()
        harness.repository.setAppForeground(false)
        harness.repository.onDefaultNetworkChanged()
        harness.repository.beginLiveRefresh()
        XCTAssertTrue(harness.repository.liveState.value.isLiveRefreshInFlight)
        harness.repository.endLiveRefresh()
        XCTAssertFalse(harness.repository.liveState.value.isLiveRefreshInFlight)
    }

    func testAwaitLiveBootstrap_returnsFailureUnchanged() async {
        let harness = makeHarness()
        let waiter = ShowerBootstrapWaiter()
        waiter.complete(.failure(ShowerTimeoutError()))
        let result = await harness.repository.awaitLiveBootstrap(waiter)
        guard case .failure(let error) = result else {
            XCTFail("expected failure")
            return
        }
        XCTAssertTrue(error is ShowerTimeoutError)
    }

    func testAwaitLiveBootstrap_returnsCompletedResult() async {
        let harness = makeHarness()
        let waiter = ShowerBootstrapWaiter()
        waiter.complete(.success(()))
        let result = await harness.repository.awaitLiveBootstrap(waiter)
        guard case .success = result else {
            XCTFail("expected success")
            return
        }
    }
}
