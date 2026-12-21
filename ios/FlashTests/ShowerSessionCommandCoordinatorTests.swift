import XCTest
@testable import Flash

/// 分配/结算与水控命令编排回归测试。
@MainActor
final class ShowerSessionCommandCoordinatorTests: XCTestCase {
    private struct SUT {
        let repository: ShowerFakeRepository
        let auth: ShowerFakeAuthRepository
        let inbox: ShowerMessageInbox
        let coordinator: ShowerSessionCommandCoordinator
    }

    private func makeSUT(assignConfirmTimeoutMs: Int = 60) -> SUT {
        let repository = ShowerFakeRepository()
        let auth = ShowerFakeAuthRepository()
        let messageBus = ShowerHomeMessageBus()
        let inbox = ShowerMessageInbox()
        inbox.observe(messageBus.publisher)
        let coordinator = ShowerSessionCommandCoordinator(
            repository: repository,
            authRepository: auth,
            messageBus: messageBus,
            assignConfirmTimeoutMs: assignConfirmTimeoutMs
        )
        return SUT(repository: repository, auth: auth, inbox: inbox, coordinator: coordinator)
    }

    private func givenCredentialPairs(_ sut: SUT, _ studentIds: String...) {
        sut.repository.credentials.send(
            ShowerCredentials(
                pairs: studentIds.map { ShowerCredentialPair(studentId: $0, password: "123456") }
            )
        )
        sut.repository.setDeviceOnline(true)
    }

    private func freeDoor(_ doorNo: Int) -> ShowerDoor {
        ShowerDoor(doorNo: doorNo, state: "free")
    }

    private func occupiedDoor(doorNo: Int, studentId: String, state: String = "waiting") -> ShowerDoor {
        ShowerDoor(doorNo: doorNo, state: state, certno: studentId)
    }

    // MARK: - 分配

    func testAssignSucceededBeforeFrameReflected_nextDoorPicksAnotherAccount() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A", "B")
        sut.repository.setDoors([freeDoor(1), freeDoor(2)])

        sut.coordinator.onDoorClick(freeDoor(1))
        let firstReturned = await showerWaitUntil { sut.repository.assignCalls.count == 1 }
        XCTAssertTrue(firstReturned)
        XCTAssertTrue(sut.coordinator.pendingDoorNos.value.contains(1))

        sut.coordinator.onDoorClick(freeDoor(2))
        let done = await showerWaitUntil {
            sut.repository.assignCalls.count == 2 && sut.coordinator.pendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.assignCalls.map { $0.doorId }, [1, 2])
        XCTAssertEqual(sut.repository.assignCalls.map { $0.pair.studentId }, ["A", "B"])
        XCTAssertEqual(sut.inbox.messages, ["操作成功", "操作成功"])
    }

    func testAssignSucceeded_frameReflected_releasesReservation() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 2_000)
        givenCredentialPairs(sut, "A", "B")
        sut.repository.setDoors([freeDoor(1), freeDoor(2)])

        sut.coordinator.onDoorClick(freeDoor(1))
        let assigned = await showerWaitUntil { sut.repository.assignCalls.count == 1 }
        XCTAssertTrue(assigned)
        XCTAssertTrue(sut.coordinator.pendingDoorNos.value.contains(1))

        sut.repository.setDoors([occupiedDoor(doorNo: 1, studentId: "A"), freeDoor(2)])
        let released = await showerWaitUntil { sut.coordinator.pendingDoorNos.value.isEmpty }
        XCTAssertTrue(released)
        XCTAssertEqual(sut.repository.assignCalls.count, 1)
    }

    func testAssignFailed_releasesAccountImmediately() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 2_000)
        givenCredentialPairs(sut, "A", "B")
        sut.repository.setDoors([freeDoor(1), freeDoor(2)])
        sut.repository.assignResult = .failure(ShowerBusinessError("分配失败"))

        sut.coordinator.onDoorClick(freeDoor(1))
        let releasedFirst = await showerWaitUntil {
            sut.repository.assignCalls.count == 1 && sut.coordinator.pendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(releasedFirst)
        sut.coordinator.onDoorClick(freeDoor(2))
        let done = await showerWaitUntil {
            sut.repository.assignCalls.count == 2 && sut.coordinator.pendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.assignCalls.map { $0.pair.studentId }, ["A", "A"])
        XCTAssertEqual(sut.inbox.messages, ["分配失败", "分配失败"])
    }

    func testAssignSucceeded_frameNeverArrives_releasesAfterTimeout() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 60)
        givenCredentialPairs(sut, "A", "B")
        sut.repository.setDoors([freeDoor(1), freeDoor(2)])

        sut.coordinator.onDoorClick(freeDoor(1))
        XCTAssertTrue(sut.coordinator.pendingDoorNos.value.contains(1))
        let released = await showerWaitUntil { sut.coordinator.pendingDoorNos.value.isEmpty }
        XCTAssertTrue(released)
        XCTAssertEqual(sut.repository.assignCalls.count, 1)
    }

    func testAssignTimeout_letsNextDoorReuseAccount() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 60)
        givenCredentialPairs(sut, "A")
        sut.repository.setDoors([freeDoor(1), freeDoor(2)])

        sut.coordinator.onDoorClick(freeDoor(1))
        let released = await showerWaitUntil { sut.coordinator.pendingDoorNos.value.isEmpty }
        XCTAssertTrue(released)

        sut.coordinator.onDoorClick(freeDoor(2))
        let done = await showerWaitUntil { sut.repository.assignCalls.count == 2 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.assignCalls.map { $0.pair.studentId }, ["A", "A"])
    }

    func testAssignPending_sameDoorReclickIgnored() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 60)
        givenCredentialPairs(sut, "A", "B")
        sut.repository.setDoors([freeDoor(1), freeDoor(2)])
        let gate = ShowerTestGate()
        sut.repository.assignGate = gate

        sut.coordinator.onDoorClick(freeDoor(1))
        sut.coordinator.onDoorClick(freeDoor(1))
        XCTAssertTrue(sut.repository.assignCalls.isEmpty)
        XCTAssertTrue(sut.coordinator.pendingDoorNos.value.contains(1))
        gate.open()

        let done = await showerWaitUntil {
            sut.repository.assignCalls.count == 1 && sut.coordinator.pendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.assignCalls.map { $0.doorId }, [1])
    }

    func testLoggedOut_emitsUnconfiguredToastAndDoesNotAssign() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        sut.auth.session.send(ShowerAuthSession())
        sut.repository.setDoors([freeDoor(1)])

        sut.coordinator.onDoorClick(freeDoor(1))

        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, [ShowerSessionCommandCoordinator.unconfiguredToast])
        XCTAssertTrue(sut.repository.assignCalls.isEmpty)
    }

    func testNoCredentialPairs_emitsUnconfiguredToast() async {
        let sut = makeSUT()
        sut.repository.setDeviceOnline(true)
        sut.repository.setDoors([freeDoor(1)])

        sut.coordinator.onDoorClick(freeDoor(1))

        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, [ShowerSessionCommandCoordinator.unconfiguredToast])
    }

    func testAllPairsBusy_emitsToast() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        sut.repository.setDoors([occupiedDoor(doorNo: 1, studentId: "A"), freeDoor(2)])

        sut.coordinator.onDoorClick(freeDoor(2))

        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, [ShowerSessionCommandCoordinator.allPairsBusyToast])
        XCTAssertTrue(sut.repository.assignCalls.isEmpty)
    }

    func testOfflineFreeDoor_ignored() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        sut.repository.setDeviceOnline(false)
        sut.repository.setDoors([freeDoor(1)])

        sut.coordinator.onDoorClick(freeDoor(1))
        try? await Task.sleep(nanoseconds: 40_000_000)

        XCTAssertTrue(sut.repository.assignCalls.isEmpty)
        XCTAssertTrue(sut.inbox.messages.isEmpty)
    }

    // MARK: - 结算

    func testSettle_trimsServerMessageAndFallsBackToOk() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 60)
        givenCredentialPairs(sut, "A")
        let mine = occupiedDoor(doorNo: 1, studentId: "A")
        sut.repository.setDoors([mine])
        sut.repository.settleResult = .success(" 结算 完成 ")

        sut.coordinator.onDoorClick(mine)
        let done = await showerWaitUntil {
            sut.repository.settleCalls.count == 1 && sut.inbox.count == 1
        }
        XCTAssertTrue(done)
        let cleared = await showerWaitUntil { sut.coordinator.pendingDoorNos.value.isEmpty }
        XCTAssertTrue(cleared)
        XCTAssertEqual(sut.inbox.messages, ["结算 完成"])
        XCTAssertEqual(sut.repository.settleCalls.first?.studentId, "A")
        XCTAssertEqual(sut.repository.settleCalls.first?.password, "123456")

        sut.inbox.reset()
        sut.repository.settleResult = .success("")
        sut.coordinator.onDoorClick(mine)
        let fallback = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(fallback)
        XCTAssertEqual(sut.inbox.messages, ["操作成功"])
    }

    func testSettleFailure_postsBusinessMessage() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        let mine = occupiedDoor(doorNo: 1, studentId: "A", state: "bathing")
        sut.repository.setDoors([mine])
        sut.repository.settleResult = .failure(ShowerBusinessError("服务端拒绝"))

        sut.coordinator.onDoorClick(mine)

        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, ["服务端拒绝"])
        XCTAssertEqual(sut.repository.settleCalls.count, 1)
    }

    func testRelease_otherStudentDoorPostsNormalizedMessageAndClearsPending() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        let other = occupiedDoor(doorNo: 1, studentId: "9999", state: "paused")
        sut.repository.setDoors([other])
        sut.repository.releaseResult = .success(" 已释放 喷头 1 ")

        sut.coordinator.onDoorClick(other)
        let done = await showerWaitUntil {
            sut.repository.releaseCalls == [1] && sut.inbox.count == 1
        }
        XCTAssertTrue(done)
        let cleared = await showerWaitUntil { sut.coordinator.pendingDoorNos.value.isEmpty }
        XCTAssertTrue(cleared)
        XCTAssertEqual(sut.inbox.messages, ["已释放 喷头 1"])
        XCTAssertTrue(sut.repository.settleCalls.isEmpty)
        XCTAssertTrue(sut.repository.assignCalls.isEmpty)

        sut.inbox.reset()
        sut.repository.releaseResult = .success("")
        sut.coordinator.onDoorClick(other)
        let fallback = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(fallback)
        XCTAssertEqual(sut.inbox.messages, ["操作成功"])
    }

    func testReleaseFailure_postsBusinessMessage() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        let other = occupiedDoor(doorNo: 1, studentId: "9999", state: "waiting")
        sut.repository.setDoors([other])
        sut.repository.releaseResult = .failure(ShowerBusinessError("喷头当前状态不允许释放"))

        sut.coordinator.onDoorClick(other)

        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, ["喷头当前状态不允许释放"])
        XCTAssertEqual(sut.repository.releaseCalls, [1])
    }

    func testReleasePending_sameDoorReclickIgnored() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        let other = occupiedDoor(doorNo: 1, studentId: "9999", state: "waiting")
        sut.repository.setDoors([other])
        let gate = ShowerTestGate()
        sut.repository.releaseGate = gate

        sut.coordinator.onDoorClick(other)
        sut.coordinator.onDoorClick(other)
        XCTAssertTrue(sut.repository.releaseCalls.isEmpty)
        XCTAssertTrue(sut.coordinator.pendingDoorNos.value.contains(1))
        gate.open()

        let done = await showerWaitUntil {
            sut.repository.releaseCalls == [1] && sut.coordinator.pendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
    }

    func testRelease_bathingOtherStudentIgnored() async {
        let sut = makeSUT()
        givenCredentialPairs(sut, "A")
        let other = occupiedDoor(doorNo: 1, studentId: "9999", state: "bathing")
        sut.repository.setDoors([other])

        sut.coordinator.onDoorClick(other)
        try? await Task.sleep(nanoseconds: 40_000_000)

        XCTAssertTrue(sut.repository.releaseCalls.isEmpty)
        XCTAssertTrue(sut.inbox.messages.isEmpty)
    }

    // MARK: - 水控

    func testWaterLongClick_unknownCacheOnFreeDoorOpensAndPostsBoardText() async {
        let sut = makeSUT()
        sut.repository.waterDoorStatusesResult = .success([1: 0x01])

        sut.coordinator.onDoorLongClick(freeDoor(1))

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.waterOpenCalls, [1])
        XCTAssertTrue(sut.repository.waterCloseCalls.isEmpty)
        XCTAssertGreaterThanOrEqual(sut.repository.waterDoorStatusesCalls, 1)
        XCTAssertEqual(sut.coordinator.waterBoardStatuses.value, [1: 0x01])
        XCTAssertEqual(sut.inbox.messages, ["已授权出水，打开电磁阀即可出水"])
    }

    func testWaterLongClick_unknownCacheOnOccupiedDoorCloses() async {
        let sut = makeSUT()
        let occupied = occupiedDoor(doorNo: 1, studentId: "1001")
        sut.repository.waterDoorStatusesResult = .success([1: 0x00])

        sut.coordinator.onDoorLongClick(occupied)

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.waterCloseCalls, [1])
        XCTAssertTrue(sut.repository.waterOpenCalls.isEmpty)
        XCTAssertEqual(sut.inbox.messages, ["已断水"])
    }

    func testWaterLongClick_knownCacheOverridesOccupancy() async {
        let sut = makeSUT()
        let occupied = occupiedDoor(doorNo: 1, studentId: "1001")
        sut.coordinator.waterBoardStatuses.send([1: 0x00])
        sut.repository.waterDoorStatusesResult = .success([1: 0x01])

        sut.coordinator.onDoorLongClick(occupied)

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.waterOpenCalls, [1])
        XCTAssertTrue(sut.repository.waterCloseCalls.isEmpty)
        XCTAssertEqual(sut.coordinator.waterBoardStatuses.value, [1: 0x01])
    }

    func testWaterLongClick_knownAuthorizedCacheOnFreeDoorCloses() async {
        let sut = makeSUT()
        sut.coordinator.waterBoardStatuses.send([1: 0x01])
        sut.repository.waterDoorStatusesResult = .success([1: 0x00])

        sut.coordinator.onDoorLongClick(freeDoor(1))

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.waterCloseCalls, [1])
        XCTAssertTrue(sut.repository.waterOpenCalls.isEmpty)
        XCTAssertEqual(sut.inbox.messages, ["已断水"])
    }

    func testWaterLongClick_resultTextDependsOnReadBackStatus() async {
        let openSUT = makeSUT()
        openSUT.repository.waterDoorStatusesResult = .success([1: 0x03])
        openSUT.coordinator.onDoorLongClick(freeDoor(1))
        let openPosted = await showerWaitUntil { openSUT.inbox.count == 1 }
        XCTAssertTrue(openPosted)
        XCTAssertEqual(openSUT.inbox.messages, ["已授权出水，请先关闭电磁阀再重新打开出水"])

        let closeSUT = makeSUT()
        closeSUT.repository.waterDoorStatusesResult = .success([1: 0x02])
        closeSUT.coordinator.onDoorLongClick(occupiedDoor(doorNo: 1, studentId: "1001"))
        let closePosted = await showerWaitUntil { closeSUT.inbox.count == 1 }
        XCTAssertTrue(closePosted)
        XCTAssertEqual(closeSUT.inbox.messages, ["已断水，电磁阀仍打开，再按一次即可关闭"])
    }

    func testWaterLongClick_failurePostsMessageAndSkipsBoardRead() async {
        let sut = makeSUT()
        sut.repository.waterOpenResult = .failure(ShowerBusinessError("水控离线"))

        sut.coordinator.onDoorLongClick(freeDoor(1))

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["水控离线"])
        XCTAssertEqual(sut.repository.waterDoorStatusesCalls, 0)
    }

    func testWaterLongClick_boardReadFailureKeepsOldStatusesAndUsesFallbackText() async {
        let sut = makeSUT()
        sut.coordinator.waterBoardStatuses.send([2: 0x01])
        sut.repository.waterDoorStatusesResult = .failure(ShowerBusinessError("读板失败"))

        sut.coordinator.onDoorLongClick(freeDoor(1))

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.coordinator.waterBoardStatuses.value, [2: 0x01])
        XCTAssertEqual(sut.inbox.messages, ["已授权出水，打开电磁阀即可出水"])
    }

    func testWaterLongClick_waterPendingReentrantIgnored() async {
        let sut = makeSUT()
        let gate = ShowerTestGate()
        sut.repository.waterOpenGate = gate
        sut.repository.waterDoorStatusesResult = .success([1: 0x01])

        sut.coordinator.onDoorLongClick(freeDoor(1))
        XCTAssertTrue(sut.coordinator.waterPendingDoorNos.value.contains(1))
        sut.coordinator.onDoorLongClick(freeDoor(1))
        gate.open()

        let done = await showerWaitUntil {
            sut.inbox.count == 1 && sut.coordinator.waterPendingDoorNos.value.isEmpty
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.waterOpenCalls.count, 1)
    }

    func testWaterLongClick_blockedWhileAssignPendingSameDoor() async {
        let sut = makeSUT(assignConfirmTimeoutMs: 60)
        givenCredentialPairs(sut, "A")
        sut.repository.setDoors([freeDoor(1)])
        let gate = ShowerTestGate()
        sut.repository.assignGate = gate

        sut.coordinator.onDoorClick(freeDoor(1))
        XCTAssertTrue(sut.coordinator.pendingDoorNos.value.contains(1))
        sut.coordinator.onDoorLongClick(freeDoor(1))
        XCTAssertTrue(sut.repository.waterOpenCalls.isEmpty)
        XCTAssertTrue(sut.coordinator.waterPendingDoorNos.value.isEmpty)

        gate.open()
        let released = await showerWaitUntil { sut.coordinator.pendingDoorNos.value.isEmpty }
        XCTAssertTrue(released)
        XCTAssertTrue(sut.repository.waterOpenCalls.isEmpty)
    }
}
