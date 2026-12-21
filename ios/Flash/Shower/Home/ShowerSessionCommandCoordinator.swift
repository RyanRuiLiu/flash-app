import Combine
import Foundation

/// 分配/结算/释放与水控命令编排：in-flight 粒度为喷头格。
///
/// 多账号可并行：不同喷头的命令同时进行，互不阻塞；同一格进行中重复点击忽略；
/// 分配进行中与已下发未推送确认的学号均视作占用，参与下一轮账号选择。
@MainActor
final class ShowerSessionCommandCoordinator {
    static let unconfiguredToast = "请先在设置中登录 Ryan Liu 账号并配置账号密码"
    static let allPairsBusyToast = "所有配置的账号均在占用中"

    private let logger = FlashLogger(name: "ShowerSessionCommandCoordinator")
    private let repository: ShowerRepository
    private let authRepository: ShowerAuthRepository
    private let messageBus: ShowerHomeMessageBus
    private let assignConfirmTimeoutMs: Int
    private let assignConfirmPollNanos: UInt64 = 20_000_000

    /// 命令进行中的喷头号集合：各格独立转圈。
    let pendingDoorNos = CurrentValueSubject<Set<Int>, Never>([])
    /// 分配命令进行中或已下发未确认的学号集合：账号选择时视作占用。
    private let pendingAssignStudentIds = CurrentValueSubject<Set<String>, Never>([])
    /// 水控命令进行中的喷头号集合。
    let waterPendingDoorNos = CurrentValueSubject<Set<Int>, Never>([])
    /// 最近一次读板结果（doorNo → status 原始字节）；仅长按链路更新。
    let waterBoardStatuses = CurrentValueSubject<[Int: Int], Never>([:])

    init(
        repository: ShowerRepository,
        authRepository: ShowerAuthRepository,
        messageBus: ShowerHomeMessageBus,
        assignConfirmTimeoutMs: Int = 5_000
    ) {
        self.repository = repository
        self.authRepository = authRepository
        self.messageBus = messageBus
        self.assignConfirmTimeoutMs = assignConfirmTimeoutMs
    }

    /// 处理喷头整格点击（主线程调用：检查与标记同帧原子）。
    func onDoorClick(_ door: ShowerDoor) {
        if pendingDoorNos.value.contains(door.doorNo) {
            return
        }
        let credentials = repository.credentials.value
        let isConfigured = authRepository.session.value.isLoggedIn && !credentials.pairs.isEmpty
        let liveState = repository.liveState.value
        let action = ShowerDoorClickActions.resolve(
            door: door,
            doors: liveState.doors,
            busyStudentIds: pendingAssignStudentIds.value,
            pairs: credentials.pairs,
            isConfigured: isConfigured,
            deviceOnline: liveState.deviceOnline
        )
        switch action {
        case .assign(let pair):
            launchAssign(doorNo: door.doorNo, pair: pair)
        case .settle(let pair):
            launchSettle(doorNo: door.doorNo, pair: pair)
        case .release:
            launchRelease(doorNo: door.doorNo)
        case .showUnconfiguredToast:
            messageBus.post(Self.unconfiguredToast)
        case .allPairsBusy:
            messageBus.post(Self.allPairsBusyToast)
        case .none:
            break
        }
    }

    private func launchAssign(doorNo: Int, pair: ShowerCredentialPair) {
        markPending(doorNo: doorNo, studentId: pair.studentId)
        Task { [weak self] in
            guard let self else { return }
            defer { self.clearPending(doorNo: doorNo, studentId: pair.studentId) }
            do {
                try await OperationTrace.run(logger: self.logger, action: "shower-assign") {
                    OperationTrace.subEvent(self.logger, "shower-assign", nil, "shower assign start doorNo=\(doorNo)")
                    do {
                        let serverMessage = try await self.repository.assignDoor(doorId: doorNo, pair: pair)
                        self.emitCommandResult(.success(serverMessage))
                        await self.awaitAssignConfirmed(doorNo: doorNo, studentId: pair.studentId)
                        OperationTrace.outcome(self.logger, "success", "shower assign confirmed doorNo=\(doorNo)")
                    } catch {
                        self.emitCommandResult(.failure(error))
                        OperationTrace.failure(self.logger, error, "shower assign failed doorNo=\(doorNo)")
                    }
                }
            } catch {
                // 记录由 OperationTrace 在内部收口。
            }
        }
    }

    private func launchSettle(doorNo: Int, pair: ShowerCredentialPair) {
        markPending(doorNo: doorNo, studentId: nil)
        Task { [weak self] in
            guard let self else { return }
            defer { self.clearPending(doorNo: doorNo, studentId: nil) }
            do {
                try await OperationTrace.run(logger: self.logger, action: "shower-settle") {
                    OperationTrace.subEvent(self.logger, "shower-settle", nil, "shower settle start doorNo=\(doorNo)")
                    do {
                        let serverMessage = try await self.repository.settleDoor(pair: pair)
                        self.emitCommandResult(.success(serverMessage))
                        OperationTrace.outcome(self.logger, "success", "shower settle finished doorNo=\(doorNo)")
                    } catch {
                        self.emitCommandResult(.failure(error))
                        OperationTrace.failure(self.logger, error, "shower settle failed doorNo=\(doorNo)")
                    }
                }
            } catch {
                // 记录由 OperationTrace 在内部收口。
            }
        }
    }

    private func launchRelease(doorNo: Int) {
        markPending(doorNo: doorNo, studentId: nil)
        Task { [weak self] in
            guard let self else { return }
            defer { self.clearPending(doorNo: doorNo, studentId: nil) }
            do {
                try await OperationTrace.run(logger: self.logger, action: "shower-release") {
                    OperationTrace.subEvent(self.logger, "shower-release", nil, "shower release start doorNo=\(doorNo)")
                    do {
                        let serverMessage = try await self.repository.releaseDoor(doorNo: doorNo)
                        self.emitCommandResult(.success(serverMessage))
                        OperationTrace.outcome(self.logger, "success", "shower release finished doorNo=\(doorNo)")
                    } catch {
                        self.emitCommandResult(.failure(error))
                        OperationTrace.failure(self.logger, error, "shower release failed doorNo=\(doorNo)")
                    }
                }
            } catch {
                // 记录由 OperationTrace 在内部收口。
            }
        }
    }

    private func markPending(doorNo: Int, studentId: String?) {
        pendingDoorNos.send(pendingDoorNos.value.union([doorNo]))
        if let studentId {
            pendingAssignStudentIds.send(pendingAssignStudentIds.value.union([studentId]))
        }
    }

    private func clearPending(doorNo: Int, studentId: String?) {
        pendingDoorNos.send(pendingDoorNos.value.subtracting([doorNo]))
        if let studentId {
            pendingAssignStudentIds.send(pendingAssignStudentIds.value.subtracting([studentId]))
        }
    }

    /// 分配成功到实时帧反映之间的占用保持：等推送显示该格已被该学号占用，超时按未确认释放。
    private func awaitAssignConfirmed(doorNo: Int, studentId: String) async {
        if Self.isAssignConfirmed(
            doors: repository.liveState.value.doors,
            doorNo: doorNo,
            studentId: studentId
        ) {
            return
        }
        let deadline = Date().addingTimeInterval(Double(max(assignConfirmTimeoutMs, 0)) / 1_000)
        while !Task.isCancelled && Date() < deadline {
            try? await Task.sleep(nanoseconds: assignConfirmPollNanos)
            if Task.isCancelled { return }
            if Self.isAssignConfirmed(
                doors: repository.liveState.value.doors,
                doorNo: doorNo,
                studentId: studentId
            ) {
                return
            }
        }
    }

    private static func isAssignConfirmed(doors: [ShowerDoor], doorNo: Int, studentId: String) -> Bool {
        doors.contains { door in
            door.doorNo == doorNo
                && door.certno == studentId
                && ShowerDoorClickActions.isOccupiedState(state: door.state)
        }
    }

    private func emitCommandResult(_ result: Result<String, Error>) {
        switch result {
        case .success(let serverMessage):
            messageBus.post(serverMessage.trimmedNonBlank ?? showerCommandOkMessage)
        case .failure(let error):
            messageBus.post(showerFailureMessage(error))
        }
    }

    /// 处理喷头长按：按读板缓存判定方向（缓存未读时按门域初值），成功后立即读板刷新。
    func onDoorLongClick(_ door: ShowerDoor) {
        if pendingDoorNos.value.contains(door.doorNo) || waterPendingDoorNos.value.contains(door.doorNo) {
            return
        }
        let cachedStatus = waterBoardStatuses.value[door.doorNo]
        let authorized: Bool
        if isKnownWaterStatus(cachedStatus) {
            authorized = isWaterAuthorized(cachedStatus)
        } else {
            authorized = ShowerDoorClickActions.isOccupiedState(state: door.state)
        }
        let action: ShowerWaterAction = authorized ? .close : .open
        setWaterPending(doorNo: door.doorNo, pending: true)
        Task { [weak self] in
            guard let self else { return }
            defer { self.setWaterPending(doorNo: door.doorNo, pending: false) }
            await self.executeWaterCommand(door: door, action: action)
        }
    }

    private func executeWaterCommand(door: ShowerDoor, action: ShowerWaterAction) async {
        let actionName = action == .close ? "shower-water-close" : "shower-water-open"
        let actionLabel = action == .close ? "CLOSE" : "OPEN"
        do {
            try await OperationTrace.run(logger: logger, action: actionName) {
                OperationTrace.subEvent(
                    self.logger,
                    actionName,
                    nil,
                    "shower water command start doorNo=\(door.doorNo) action=\(actionLabel)"
                )
                do {
                    switch action {
                    case .close:
                        try await self.repository.waterClose(doorNo: door.doorNo)
                    case .open:
                        try await self.repository.waterOpen(doorNo: door.doorNo)
                    }
                    await self.refreshWaterBoardStatuses()
                    let status = self.waterBoardStatuses.value[door.doorNo]
                    self.messageBus.post(waterActionResultText(action: action, status: status))
                    OperationTrace.outcome(
                        self.logger,
                        "success",
                        "shower water command succeeded doorNo=\(door.doorNo) action=\(actionLabel)"
                    )
                } catch {
                    self.messageBus.post(showerFailureMessage(error))
                    OperationTrace.failure(
                        self.logger,
                        error,
                        "shower water command failed doorNo=\(door.doorNo) action=\(actionLabel)"
                    )
                }
            }
        } catch {
            // 记录由 OperationTrace 在内部收口。
        }
    }

    /// 读板刷新描边数据；读失败只落日志（描边保持上一次状态）。
    private func refreshWaterBoardStatuses() async {
        do {
            let statuses = try await repository.waterDoorStatuses()
            waterBoardStatuses.send(statuses)
        } catch {
            OperationTrace.failure(logger, error, "水控板状态刷新失败")
        }
    }

    private func setWaterPending(doorNo: Int, pending: Bool) {
        let current = waterPendingDoorNos.value
        waterPendingDoorNos.send(pending ? current.union([doorNo]) : current.subtracting([doorNo]))
    }
}