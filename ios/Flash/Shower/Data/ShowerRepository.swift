import Combine
import Foundation

/// 浴室状态仓库入口：本地凭据 + 实时状态 + 远端命令与会话控制。
protocol ShowerRepository: AnyObject {
    var credentials: CurrentValueSubject<ShowerCredentials, Never> { get }
    var isLiveSocketConnected: CurrentValueSubject<Bool, Never> { get }
    var deviceOnline: CurrentValueSubject<Bool, Never> { get }
    var doors: CurrentValueSubject<[ShowerDoor], Never> { get }
    var clockSkewSeconds: CurrentValueSubject<Double, Never> { get }
    var hasCompletedLiveRefresh: CurrentValueSubject<Bool, Never> { get }
    var isLiveRefreshInFlight: CurrentValueSubject<Bool, Never> { get }
    var liveRefreshFailed: CurrentValueSubject<Bool, Never> { get }
    var holdState: CurrentValueSubject<ShowerHoldState, Never> { get }

    func saveCredentials(_ credentials: ShowerCredentials) async throws
    func assignDoor(doorId: Int, pair: ShowerCredentialPair) async throws -> String
    func settleDoor(pair: ShowerCredentialPair) async throws -> String
    func waterOpen(doorNo: Int) async throws
    func waterClose(doorNo: Int) async throws
    func waterDoorStatuses() async throws -> [Int: Int]
    func refreshHoldStatus() async throws -> ShowerHoldState
    func setHold() async throws -> ShowerHoldState
    func resumePower() async throws -> ShowerResumeOutcome

    func setAppForeground(_ foreground: Bool)
    func onDefaultNetworkChanged()
    func beginLiveBootstrap() -> ShowerBootstrapWaiter
    func awaitLiveBootstrap(_ waiter: ShowerBootstrapWaiter) async -> Result<Void, Error>
    func reconcileLiveState() async -> Result<Void, Error>
    func setLiveSessionEnsureHandler(_ handler: @escaping () -> Void)
    func setLiveRefreshInFlight(_ inFlight: Bool)
    func applyLiveRefreshOutcome(_ result: Result<Void, Error>)
}

/// 浴室状态仓库实现。
final class ShowerRepositoryImpl: ShowerRepository {
    private let logger = FlashLogger(name: "ShowerRepositoryImpl")
    private let localDataSource: ShowerLocalDataSource
    private let liveStateStore: ShowerLiveStateStore
    private let remoteDataSource: ShowerRemoteDataSource
    private let liveDataSource: ShowerLiveDataSource
    private let bootstrapTimeoutMs: Int

    let credentials: CurrentValueSubject<ShowerCredentials, Never>

    private let isLiveRefreshInFlightSubject = CurrentValueSubject<Bool, Never>(false)
    private let holdStateSubject = CurrentValueSubject<ShowerHoldState, Never>(.none)

    init(
        localDataSource: ShowerLocalDataSource,
        liveStateStore: ShowerLiveStateStore,
        remoteDataSource: ShowerRemoteDataSource,
        liveDataSource: ShowerLiveDataSource,
        bootstrapTimeoutMs: Int = ShowerApiConfig.bootstrapTimeoutMs
    ) {
        self.localDataSource = localDataSource
        self.liveStateStore = liveStateStore
        self.remoteDataSource = remoteDataSource
        self.liveDataSource = liveDataSource
        self.bootstrapTimeoutMs = bootstrapTimeoutMs
        self.credentials = localDataSource.credentials
    }

    var isLiveSocketConnected: CurrentValueSubject<Bool, Never> { liveStateStore.isSocketConnected }
    var deviceOnline: CurrentValueSubject<Bool, Never> { liveStateStore.deviceOnline }
    var doors: CurrentValueSubject<[ShowerDoor], Never> { liveStateStore.doors }
    var clockSkewSeconds: CurrentValueSubject<Double, Never> { liveStateStore.clockSkewSeconds }
    var hasCompletedLiveRefresh: CurrentValueSubject<Bool, Never> { liveStateStore.hasCompletedLiveRefresh }
    var isLiveRefreshInFlight: CurrentValueSubject<Bool, Never> { isLiveRefreshInFlightSubject }
    var liveRefreshFailed: CurrentValueSubject<Bool, Never> { liveStateStore.liveRefreshFailed }
    var holdState: CurrentValueSubject<ShowerHoldState, Never> { holdStateSubject }

    func saveCredentials(_ credentials: ShowerCredentials) async throws {
        try localDataSource.saveCredentials(credentials)
    }

    func assignDoor(doorId: Int, pair: ShowerCredentialPair) async throws -> String {
        let envelope = try await remoteDataSource.postJson(
            path: ShowerApiConfig.pathAssign,
            jsonBody: [
                ShowerApiConfig.fieldDoorNo: doorId,
                ShowerApiConfig.fieldCertNo: pair.studentId.trimmingCharacters(in: .whitespacesAndNewlines),
                ShowerApiConfig.fieldPassword: pair.password,
            ]
        )
        return envelope.toastText(fallback: "")
    }

    func settleDoor(pair: ShowerCredentialPair) async throws -> String {
        let envelope = try await remoteDataSource.postJson(
            path: ShowerApiConfig.pathSettle,
            jsonBody: [
                ShowerApiConfig.fieldCertNo: pair.studentId.trimmingCharacters(in: .whitespacesAndNewlines),
                ShowerApiConfig.fieldPassword: pair.password,
            ]
        )
        return envelope.toastText(fallback: "")
    }

    func waterOpen(doorNo: Int) async throws {
        let envelope = try await remoteDataSource.waterOpen(doorNo: doorNo)
        try requireOk(envelope)
    }

    func waterClose(doorNo: Int) async throws {
        let envelope = try await remoteDataSource.waterClose(doorNo: doorNo)
        try requireOk(envelope)
    }

    func waterDoorStatuses() async throws -> [Int: Int] {
        let raw = try await remoteDataSource.waterStatus()
        return try parseWaterDoorStatuses(raw)
    }

    func refreshHoldStatus() async throws -> ShowerHoldState {
        let raw = try await remoteDataSource.getJsonOrNotFound(path: ShowerApiConfig.pathHold)
        let state: ShowerHoldState
        if let raw {
            let dto = try JSONDecoder().decode(ShowerHoldStatusDTO.self, from: Data(raw.utf8))
            state = try Self.toHoldState(dto.state)
        } else {
            state = .none
        }
        holdStateSubject.send(state)
        return state
    }

    func setHold() async throws -> ShowerHoldState {
        let raw = try await remoteDataSource.postJsonRaw(path: ShowerApiConfig.pathHold, jsonBody: [:])
        let dto = try JSONDecoder().decode(ShowerHoldStatusDTO.self, from: Data(raw.utf8))
        let state = try Self.toHoldState(dto.state)
        holdStateSubject.send(state)
        return state
    }

    func resumePower() async throws -> ShowerResumeOutcome {
        let raw = try await remoteDataSource.postJsonRaw(path: ShowerApiConfig.pathHoldResume, jsonBody: [:])
        let dto = try JSONDecoder().decode(ShowerHoldResumeDTO.self, from: Data(raw.utf8))
        let outcome = try Self.toResumeOutcome(dto.outcome)
        holdStateSubject.send(.none)
        return outcome
    }

    func setAppForeground(_ foreground: Bool) {
        liveDataSource.setAppForeground(foreground)
    }

    func onDefaultNetworkChanged() {
        liveDataSource.onDefaultNetworkChanged()
    }

    func beginLiveBootstrap() -> ShowerBootstrapWaiter {
        liveDataSource.setPolicyShouldConnect(true)
        return liveDataSource.beginForceReconnect()
    }

    func awaitLiveBootstrap(_ waiter: ShowerBootstrapWaiter) async -> Result<Void, Error> {
        let timeoutMs = bootstrapTimeoutMs
        let timeoutTask = Task {
            do {
                try await Task.sleep(nanoseconds: UInt64(max(timeoutMs, 0)) * 1_000_000)
            } catch {
                return
            }
            waiter.complete(.failure(ShowerTimeoutError()))
        }
        defer { timeoutTask.cancel() }
        let result = await waiter.wait()
        if case .failure(let error) = result, error is ShowerTimeoutError {
            // 引导超时统一映射；文案仍走 showerFailureMessage 的「网络异常，请稍后重试」回落。
            OperationTrace.failure(logger, nil, "浴室引导等待超时")
            return .failure(URLError(.timedOut))
        }
        return result
    }

    func reconcileLiveState() async -> Result<Void, Error> {
        await liveDataSource.reconcileSnapshot()
    }

    func setLiveSessionEnsureHandler(_ handler: @escaping () -> Void) {
        liveDataSource.setSessionEnsureHandler(handler)
    }

    func setLiveRefreshInFlight(_ inFlight: Bool) {
        isLiveRefreshInFlightSubject.send(inFlight)
    }

    func applyLiveRefreshOutcome(_ result: Result<Void, Error>) {
        liveStateStore.applyLiveRefreshOutcome(result)
    }

    /// 命令结果只认 `status=ok`；失败抛出服务端终态文案供 Toast。
    private func requireOk(_ envelope: ShowerApiEnvelope) throws {
        if !envelope.isOk {
            let message = envelope.terminalMessage.trimmedNonBlank ?? envelope.reasonCode
            throw ShowerBusinessError(message)
        }
    }

    /// `water` 响应 → `door_no → status 原始字节`。
    private func parseWaterDoorStatuses(_ raw: String) throws -> [Int: Int] {
        guard let data = raw.data(using: .utf8),
              let root = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            throw ShowerBusinessError("water/status 响应解析失败")
        }
        guard let dataObject = ShowerJsonSupport.object(root["data"]) else {
            throw ShowerBusinessError("water/status 缺少 data")
        }
        guard let boards = ShowerJsonSupport.array(dataObject["boards"]) else {
            throw ShowerBusinessError("water/status 缺少 boards")
        }
        var statuses: [Int: Int] = [:]
        for boardElement in boards {
            guard let board = ShowerJsonSupport.object(boardElement),
                  let doors = ShowerJsonSupport.array(board["doors"]) else {
                continue
            }
            for doorElement in doors {
                guard let door = ShowerJsonSupport.object(doorElement),
                      let doorNo = ShowerJsonSupport.int(door["door_no"]),
                      let status = ShowerJsonSupport.int(door["status"]) else {
                    continue
                }
                statuses[doorNo] = status
            }
        }
        return statuses
    }

    private static func toHoldState(_ raw: String) throws -> ShowerHoldState {
        switch raw {
        case "pending":
            return .pending
        case "arming":
            return .arming
        case "applied":
            return .applied
        default:
            throw ShowerBusinessError("未知 hold state: \(raw)")
        }
    }

    private static func toResumeOutcome(_ raw: String) throws -> ShowerResumeOutcome {
        switch raw {
        case "resumed":
            return .resumed
        case "cancelled":
            return .cancelled
        case "not-holding":
            return .notHolding
        default:
            throw ShowerBusinessError("未知 resume outcome: \(raw)")
        }
    }
}

private struct ShowerHoldStatusDTO: Decodable {
    let state: String
}

private struct ShowerHoldResumeDTO: Decodable {
    let outcome: String
}