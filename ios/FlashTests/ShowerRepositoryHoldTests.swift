import XCTest
@testable import Flash

/// 延长服务（hold）仓库回归测试：现状查询四态、404 映射、登记/恢复结果与 problem+json 原文。
final class ShowerRepositoryHoldTests: XCTestCase {
    private static let deviceId = "1c94310a536777d6"
    private static let holdStatusAppliedJson = """
    {
      "device_id": "1c94310a536777d6",
      "state": "applied",
      "hold_source": "manual",
      "hold_started_at": "2026-11-22T15:48:22.201Z",
      "hold_offset_s": 1320,
      "resume_at": "2026-11-22T16:09:22.201Z",
      "arming_deadline": "2026-11-23T15:58:21.426Z",
      "total": 0,
      "reassigned_count": 0,
      "pending": [],
      "past_close": false,
      "idle": true
    }
    """
    private static let holdStatusPendingJson = """
    {
      "device_id": "1c94310a536777d6",
      "state": "pending",
      "hold_source": "manual",
      "hold_started_at": "2026-11-24T16:01:31.000Z",
      "hold_offset_s": null,
      "resume_at": "",
      "arming_deadline": "",
      "total": 0,
      "reassigned_count": 0,
      "pending": [],
      "past_close": false,
      "idle": true
    }
    """

    private func makeHarness() -> ShowerRepositoryHarness {
        let harness = ShowerRepositoryHarness()
        harness.signIn()
        return harness
    }

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    func testRefreshHoldStatus_appliedMarksApplied() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(Self.holdStatusAppliedJson)

        let state = try await harness.repository.refreshHoldStatus()

        XCTAssertEqual(state, .applied)
        XCTAssertEqual(harness.repository.holdState.value, .applied)
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "GET")
        XCTAssertEqual(
            request.url?.path,
            "/api/v1/devices/\(Self.deviceId)/hold"
        )
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer test-token")
    }

    func testRefreshHoldStatus_pendingAndArmingMapThrough() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(Self.holdStatusPendingJson)
        let pending = try await harness.repository.refreshHoldStatus()
        XCTAssertEqual(pending, .pending)
        XCTAssertEqual(harness.repository.holdState.value, .pending)

        StubURLProtocol.enqueue(#"{"device_id":"\(Self.deviceId)","state":"arming"}"#)
        let arming = try await harness.repository.refreshHoldStatus()
        XCTAssertEqual(arming, .arming)
        XCTAssertEqual(harness.repository.holdState.value, .arming)
    }

    func testRefreshHoldStatus_404MapsToNone() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(
            #"{"status":404,"title":"未在延长中"}"#,
            statusCode: 404
        )
        let state = try await harness.repository.refreshHoldStatus()
        XCTAssertEqual(state, .none)
        XCTAssertEqual(harness.repository.holdState.value, .none)
    }

    func testRefreshHoldStatus_failureKeepsState() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(Self.holdStatusAppliedJson)
        _ = try await harness.repository.refreshHoldStatus()
        XCTAssertEqual(harness.repository.holdState.value, .applied)

        // 队列为空时桩返回 500，视为失败并保留旧状态。
        do {
            _ = try await harness.repository.refreshHoldStatus()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(harness.repository.holdState.value, .applied)
        }
    }

    func testRefreshHoldStatus_unknownStateFailsAndKeepsState() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(Self.holdStatusAppliedJson)
        _ = try await harness.repository.refreshHoldStatus()
        StubURLProtocol.enqueue(#"{"device_id":"\(Self.deviceId)","state":"mystery"}"#)

        do {
            _ = try await harness.repository.refreshHoldStatus()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "未知 hold state: mystery")
        }
        XCTAssertEqual(harness.repository.holdState.value, .applied)
    }

    func testSetHold_postsEmptyJsonAndMarksReturnedState() async throws {
        let harness = makeHarness()
        StubURLProtocol.enqueue(Self.holdStatusPendingJson)

        let state = try await harness.repository.setHold()

        XCTAssertEqual(state, .pending)
        XCTAssertEqual(harness.repository.holdState.value, .pending)
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/v1/devices/\(Self.deviceId)/hold")
        XCTAssertEqual(String(data: request.httpBody ?? Data(), encoding: .utf8), "{}")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer test-token")
    }

    func testResumePower_resumedCancelledNotHoldingAllMarkNone() async throws {
        let cases: [(String, ShowerResumeOutcome)] = [
            (#"{"device_id":"\#(Self.deviceId)","previous_state":"applied","outcome":"resumed","clock_restored":true}"#, .resumed),
            (#"{"device_id":"\#(Self.deviceId)","previous_state":"pending","outcome":"cancelled","clock_restored":false}"#, .cancelled),
            (#"{"device_id":"\#(Self.deviceId)","previous_state":null,"outcome":"not-holding","clock_restored":false}"#, .notHolding),
        ]
        for (body, expected) in cases {
            let harness = makeHarness()
            StubURLProtocol.reset()
            harness.repository.holdState.send(.applied)
            StubURLProtocol.enqueue(body)

            let outcome = try await harness.repository.resumePower()

            XCTAssertEqual(outcome, expected)
            XCTAssertEqual(harness.repository.holdState.value, .none)
            let request = try XCTUnwrap(StubURLProtocol.requests.first)
            XCTAssertEqual(request.httpMethod, "POST")
            XCTAssertEqual(request.url?.path, "/api/v1/devices/\(Self.deviceId)/resume")
            XCTAssertEqual(String(data: request.httpBody ?? Data(), encoding: .utf8), "{}")
            XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer test-token")
        }
    }

    func testResumePower_unknownOutcomeFailsAndKeepsState() async throws {
        let harness = makeHarness()
        harness.repository.holdState.send(.applied)
        StubURLProtocol.enqueue(#"{"device_id":"\(Self.deviceId)","outcome":"mystery"}"#)

        do {
            _ = try await harness.repository.resumePower()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(error as? ShowerBusinessError, ShowerBusinessError("未知 resume outcome: mystery"))
        }
        XCTAssertEqual(harness.repository.holdState.value, .applied)
    }

    func testResumePower_problemJsonKeepsStateAndCarriesDetail() async throws {
        let harness = makeHarness()
        harness.repository.holdState.send(.applied)
        let problemJson = """
        {
          "type": "/problems/hold-arming-pending",
          "status": 409,
          "title": "...",
          "detail": "整夜布防已设置，设备时间尚未写入，请稍后重试"
        }
        """
        StubURLProtocol.enqueue(problemJson, statusCode: 409)

        do {
            _ = try await harness.repository.resumePower()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(
                (error as? ShowerBusinessError)?.message,
                "整夜布防已设置，设备时间尚未写入，请稍后重试"
            )
        }
        XCTAssertEqual(harness.repository.holdState.value, .applied)
    }
}