import Combine
import Foundation

/// 状态卡界面状态快照。
struct ShowerStatusCardUiState: Equatable {
    var hasCompletedLiveRefresh = false
    var isLiveRefreshInFlight = false
    var liveRefreshFailed = false
    var deviceOnline = false
    var doors: [ShowerDoor] = []
    var clockSkewSeconds = 0.0
    var credentials = ShowerCredentials()
    var holdState: ShowerHoldState = .none
    var pendingDoorNos: Set<Int> = []
    var waterPendingDoorNos: Set<Int> = []
    var waterBoardStatuses: [Int: Int] = [:]
    var phase: ShowerStatusContentPhase = .loading
}

/// 浴室状态主页卡 ViewModel：暴露仓库/命令协调器，收敛刷新入口与延长服务切换。
@MainActor
final class ShowerStatusCardViewModel: ObservableObject {
    let repository: ShowerRepository
    let commandCoordinator: ShowerSessionCommandCoordinator
    let messageBus: ShowerHomeMessageBus
    private let refreshCoordinator: ShowerStatusRefreshCoordinator
    private let logger = FlashLogger(name: "ShowerStatusCardViewModel")

    @Published private(set) var uiState = ShowerStatusCardUiState()

    private var holdToggleInFlight = false
    private var holdRefreshTask: Task<Void, Never>?
    private var holdRefreshToken = 0
    private var observationTasks: [Task<Void, Never>] = []
    private var cancellables = Set<AnyCancellable>()

    init(
        repository: ShowerRepository,
        commandCoordinator: ShowerSessionCommandCoordinator,
        messageBus: ShowerHomeMessageBus,
        refreshCoordinator: ShowerStatusRefreshCoordinator
    ) {
        self.repository = repository
        self.commandCoordinator = commandCoordinator
        self.messageBus = messageBus
        self.refreshCoordinator = refreshCoordinator
        startObserving()
    }

    deinit {
        observationTasks.forEach { $0.cancel() }
    }

    private func startObserving() {
        observe(repository.hasCompletedLiveRefresh)
        observe(repository.isLiveRefreshInFlight)
        observe(repository.liveRefreshFailed)
        observe(repository.deviceOnline)
        observe(repository.doors)
        observe(repository.clockSkewSeconds)
        observe(repository.credentials)
        observe(repository.holdState)
        observe(commandCoordinator.pendingDoorNos)
        observe(commandCoordinator.waterPendingDoorNos)
        observe(commandCoordinator.waterBoardStatuses)
        messageBus.publisher
            .sink { message in
                Task { @MainActor in
                    FlashToastCenter.shared.show(message)
                }
            }
            .store(in: &cancellables)
    }

    private func observe<P: Publisher>(_ publisher: P) where P.Failure == Never {
        let task = Task { [weak self] in
            for await _ in publisher.values {
                if Task.isCancelled { break }
                guard let self else { break }
                self.publishState()
            }
        }
        observationTasks.append(task)
    }

    private func publishState() {
        let hasCompleted = repository.hasCompletedLiveRefresh.value
        let inFlight = repository.isLiveRefreshInFlight.value
        let failed = repository.liveRefreshFailed.value
        let online = repository.deviceOnline.value
        let doors = repository.doors.value
        let phase = ShowerDoorStatePresentation.resolveContentPhase(
            liveRefreshFailed: failed,
            hasCompletedLiveRefresh: hasCompleted,
            isLiveRefreshInFlight: inFlight,
            deviceOnline: online,
            doors: doors
        )
        let next = ShowerStatusCardUiState(
            hasCompletedLiveRefresh: hasCompleted,
            isLiveRefreshInFlight: inFlight,
            liveRefreshFailed: failed,
            deviceOnline: online,
            doors: doors,
            clockSkewSeconds: repository.clockSkewSeconds.value,
            credentials: repository.credentials.value,
            holdState: repository.holdState.value,
            pendingDoorNos: commandCoordinator.pendingDoorNos.value,
            waterPendingDoorNos: commandCoordinator.waterPendingDoorNos.value,
            waterBoardStatuses: commandCoordinator.waterBoardStatuses.value,
            phase: phase
        )
        if next != uiState {
            uiState = next
        }
    }

    /// 下拉 / 回前台统一刷新入口：同时拉取延长服务现状。
    func refresh() {
        Task { [weak self] in
            await self?.refreshAwait()
        }
    }

    /// 等待实时状态核对与延长服务刷新均结束（下拉刷新等待其完成）。
    func refreshAwait() async {
        async let live: Result<Void, Error> = refreshCoordinator.refresh()
        async let hold: Void = refreshHoldAwait()
        _ = await (live, hold)
    }

    private func refreshHoldAwait() async {
        if let existing = holdRefreshTask {
            await existing.value
            return
        }
        holdRefreshToken += 1
        let token = holdRefreshToken
        let task = Task { [weak self] in
            guard let self else { return }
            try? await OperationTrace.run(logger: self.logger, action: "shower-hold-refresh") {
                do {
                    _ = try await self.repository.refreshHoldStatus()
                    OperationTrace.success(self.logger, "shower hold status refreshed")
                } catch {
                    OperationTrace.failure(self.logger, error, "shower hold status refresh failed")
                }
            }
        }
        holdRefreshTask = task
        await task.value
        if holdRefreshToken == token {
            holdRefreshTask = nil
        }
    }

    /// 长按切换今晚延长服务：先查现状再决定登记或恢复；成功反馈由边框变化与文案承载。
    func toggleHold() {
        if holdToggleInFlight { return }
        holdToggleInFlight = true
        Task { [weak self] in
            guard let self else { return }
            defer { self.holdToggleInFlight = false }
            try? await OperationTrace.run(logger: self.logger, action: "shower-hold-toggle") {
                do {
                    let state = try await self.repository.refreshHoldStatus()
                    if state == ShowerHoldState.none {
                        do {
                            let next = try await self.repository.setHold()
                            self.messageBus.post(Self.enabledMessage(next))
                            OperationTrace.success(self.logger, "shower hold enabled")
                        } catch {
                            self.messageBus.post(showerFailureMessage(error))
                            OperationTrace.failure(self.logger, error, "shower hold enable failed")
                        }
                    } else {
                        do {
                            let outcome = try await self.repository.resumePower()
                            self.messageBus.post(Self.resumedMessage(outcome))
                            OperationTrace.success(self.logger, "shower power plan resumed")
                        } catch {
                            self.messageBus.post(showerFailureMessage(error))
                            OperationTrace.failure(self.logger, error, "shower power plan resume failed")
                        }
                    }
                } catch {
                    self.messageBus.post(showerFailureMessage(error))
                    OperationTrace.failure(self.logger, error, "shower hold status refresh failed")
                }
            }
        }
    }

    static func enabledMessage(_ state: ShowerHoldState) -> String {
        switch state {
        case .pending: return "已预约今晚延长服务，将在触发窗内生效"
        case .arming: return "延长布防已写入，等待拨钟"
        case .applied: return "已开启今晚延长服务"
        case .none: return "当前未开启今晚延长服务"
        }
    }

    static func resumedMessage(_ outcome: ShowerResumeOutcome) -> String {
        switch outcome {
        case .resumed: return "已恢复常规电源计划"
        case .cancelled: return "已取消今晚延长服务（尚未生效）"
        case .notHolding: return "当前不在延长中"
        }
    }
}