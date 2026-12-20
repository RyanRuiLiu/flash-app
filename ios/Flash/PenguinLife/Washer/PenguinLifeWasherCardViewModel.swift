import Combine
import Foundation

/// 首页洗衣机卡 UI 状态（metric 行数据源）。
struct PenguinLifeWasherCardUiState: Equatable {
    var isLoading: Bool = true
    var isLoggedIn: Bool = false
    /// 格子清单：预设机在前，扫码添加的动态机居中，仅由账号运行单发现的机台在后。
    var devices: [PenguinLifeWasherPreset] = []
    var entries: [String: PenguinLifeWasherStatusEntry?] = [:]
    var runningOrders: [String: PenguinLifeWasherRunningOrder] = [:]
}

/// 首页洗衣机卡状态源：预设机与扫码添加的动态机 + 设备短状态 + 当前用户运行中订单。
@MainActor
final class PenguinLifeWasherCardViewModel: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeWasherCardViewModel")
    private let deviceRepository: PenguinLifeDeviceRepository
    private let orderRepository: PenguinLifeWasherOrderRepository
    private let sessionHolder: PenguinLifeSessionHolder
    private let runningOrderStore: PenguinLifeWasherRunningOrderStore
    private let scannedStore: PenguinLifeWasherScannedStore

    /// 预设设备清单（开发期配置）。
    private let presetDevices: [PenguinLifeWasherPreset] = PenguinLifeWasherDevices.all

    private var entries: [String: PenguinLifeWasherStatusEntry?] = [:]
    private var runningOrders: [String: PenguinLifeWasherRunningOrder] = [:]
    private var isLoading = true
    private var isLoggedIn = false
    private let refreshExecutor: RefreshExecutor
    private var sessionObserverId: UUID?

    /// 卡片状态。
    @Published private(set) var cardState: PenguinLifeWasherCardUiState

    init(
        deviceRepository: PenguinLifeDeviceRepository,
        orderRepository: PenguinLifeWasherOrderRepository,
        sessionHolder: PenguinLifeSessionHolder,
        runningOrderStore: PenguinLifeWasherRunningOrderStore,
        scannedStore: PenguinLifeWasherScannedStore,
        networkWatcher: NetworkWatcher
    ) {
        self.deviceRepository = deviceRepository
        self.orderRepository = orderRepository
        self.sessionHolder = sessionHolder
        self.runningOrderStore = runningOrderStore
        self.scannedStore = scannedStore
        self.refreshExecutor = RefreshExecutor(networkWatcher: networkWatcher, logger: logger)
        self.isLoggedIn = sessionHolder.session.isLoggedIn
        self.cardState = PenguinLifeWasherCardUiState(devices: presetDevices)
        publishCardState()
        refreshOnEntry(reason: "entry")
        // 未登录 → 登录跃迁时再刷一次，补齐运行中订单；登出清运行单内存，设备短状态保留展示。
        sessionObserverId = sessionHolder.addObserver { [weak self] session in
            Task { @MainActor [weak self] in
                self?.handleSessionChange(session)
            }
        }
    }

    /// 卡片点击的瞬时提示（未登录指引等）。
    func showMessage(_ message: String) {
        FlashToastCenter.shared.show(message)
    }

    private func handleSessionChange(_ session: PenguinLifeSession) {
        let wasLoggedIn = isLoggedIn
        let loggedIn = session.isLoggedIn
        isLoggedIn = loggedIn
        if !wasLoggedIn && loggedIn {
            refreshOnEntry(reason: "login")
        }
        if !loggedIn {
            runningOrders = [:]
        }
        publishCardState()
    }

    private func publishCardState() {
        let scanned = scannedStore.entries
        let persistent = presetDevices + scanned.map { item in
            PenguinLifeWasherPreset(goodsId: item.goodsId, name: item.name)
        }
        let persistentIds = Set(persistent.map { $0.goodsId })
        let ephemeral = runningOrders.keys
            .filter { goodsId in !persistentIds.contains(goodsId) }
            .sorted()
            .map { goodsId in
                PenguinLifeWasherPreset(
                    goodsId: goodsId,
                    name: PenguinLifeWasherDevices.fallbackName
                )
            }
        cardState = PenguinLifeWasherCardUiState(
            isLoading: isLoading,
            isLoggedIn: isLoggedIn,
            devices: persistent + ephemeral,
            entries: entries,
            runningOrders: runningOrders
        )
    }

    /// 回前台 / 下拉刷新 / 页面重新可见；reason 进入刷新执行器日志。
    func refreshOnEntry(reason: String = "entry") {
        Task { [weak self] in
            await self?.refreshAwait(reason: reason)
        }
    }

    /// 等待本次刷新执行器结束（下拉刷新等待其完成）。
    func refreshAwait(reason: String = "entry") async {
        isLoggedIn = sessionHolder.session.isLoggedIn
        publishCardState()
        _ = await refreshExecutor.run(reason: reason) { [weak self] _ in
            guard let self else { return .success(()) }
            return await self.refreshOnce()
        }
    }

    private func refreshOnce() async -> Result<Void, Error> {
        do {
            return try await OperationTrace.run(logger: logger, action: "washer-card-refresh") {
                defer { self.finishRefresh() }
                let scanned = self.scannedStore.entries
                let goodsIds = Set(
                    self.presetDevices.map { $0.goodsId } + scanned.map { $0.goodsId }
                )
                let ordersTask = Task { @MainActor [weak self] in
                    guard let self else { return Result<Bool, Error>.success(false) }
                    if self.sessionHolder.session.isLoggedIn {
                        return await self.refreshRunningOrders(preferredGoodsIds: goodsIds)
                    }
                    self.runningOrders = [:]
                    self.publishCardState()
                    return Result<Bool, Error>.success(false)
                }
                let devicesTask = Task { @MainActor [weak self] in
                    guard let self else { return Result<Void, Error>.success(()) }
                    return await self.refreshDeviceEntries(goodsIds: goodsIds)
                }
                let listResult = await ordersTask.value
                let entriesResult = await devicesTask.value
                var listSucceeded = false
                let error: Error?
                switch listResult {
                case .success:
                    listSucceeded = true
                    error = entriesResult.failureError
                case .failure(let failure):
                    error = failure
                }
                if let error {
                    OperationTrace.failure(self.logger, error, "washer card refresh failed")
                    return Result<Void, Error>.failure(error)
                }
                if listSucceeded {
                    await self.pruneScannedDevices(scanned)
                }
                OperationTrace.success(self.logger, "washer card refreshed")
                return Result<Void, Error>.success(())
            }
        } catch {
            finishRefresh()
            return .failure(error)
        }
    }

    private func finishRefresh() {
        isLoading = false
        publishCardState()
    }

    /// 设备短状态并发获取；传输失败计入本次刷新失败（执行器据此重试），
    /// 业务失败只落空值，避免单台设备停用拖累整卡重试。
    private func refreshDeviceEntries(goodsIds: Set<String>) async -> Result<Void, Error> {
        isLoading = true
        publishCardState()
        let repository = deviceRepository
        let logger = self.logger
        let collected = await withTaskGroup(
            of: (String, PenguinLifeWasherStatusEntry?, Error?).self
        ) { group in
            for goodsId in goodsIds {
                group.addTask {
                    do {
                        let device = try await repository.fetchWasherDevice(goodsId: goodsId)
                        return (goodsId, device.toWasherStatusEntry(), nil)
                    } catch {
                        OperationTrace.failure(logger, error, "设备短状态获取失败")
                        let isTransport = penguinLifeBusinessMessageOrNull(error) == nil
                        return (goodsId, nil, isTransport ? error : nil)
                    }
                }
            }
            var result: [(String, PenguinLifeWasherStatusEntry?, Error?)] = []
            for await item in group {
                result.append(item)
            }
            return result
        }
        var newEntries: [String: PenguinLifeWasherStatusEntry?] = [:]
        var transportError: Error?
        for (goodsId, entry, error) in collected {
            newEntries.updateValue(entry, forKey: goodsId)
            if transportError == nil, let error {
                transportError = error
            }
        }
        entries = newEntries
        isLoading = false
        publishCardState()
        if let transportError {
            return .failure(transportError)
        }
        return .success(())
    }

    /// 返回 order/list 是否成功（本人会话有效证明，供剔除步骤防误删）。
    private func refreshRunningOrders(preferredGoodsIds: Set<String>) async -> Result<Bool, Error> {
        let items: [PenguinLifeWasherOrderListItem]
        do {
            items = try await orderRepository.fetchWasherStatusOrders(
                pageSize: Self.pageSize,
                displayTag: Self.displayTagWashAndDry
            )
        } catch {
            OperationTrace.failure(logger, error, "运行订单刷新失败，运行单已清空")
            runningOrders = await refreshRegisteredOrders()
            publishCardState()
            return .failure(error)
        }
        let repository = orderRepository
        let own = await withTaskGroup(of: PenguinLifeWasherRunningOrder.self) { group in
            for item in items {
                guard let order = item.toWasherRunningOrder(preferredGoodsIds: preferredGoodsIds) else {
                    continue
                }
                group.addTask {
                    let withTime = await order.withServerCompleteTime { orderId in
                        try? await repository.fetchOrderDetail(orderId: orderId, payToken: nil)
                    }
                    return await withTime.withFaultText { orderNo in
                        await repository.fetchFaultSolution(orderNo: orderNo, payToken: nil)
                    }
                }
            }
            var result: [String: PenguinLifeWasherRunningOrder] = [:]
            for await order in group {
                result[order.goodsId] = order
            }
            return result
        }
        let registered = await refreshRegisteredOrders()
        // 同设备并存时登记单优先（物理上同一台机器不会同时运行两单）。
        runningOrders = own.merging(registered) { _, registeredOrder in registeredOrder }
        publishCardState()
        return .success(true)
    }

    /// 扫码登记剔除：无运行单且订单已终结（完成/失效/判非）即移除，
    /// 状态未知与传输失败保留待重试。
    private func pruneScannedDevices(_ scanned: [PenguinLifeWasherScannedEntry]) async {
        for entry in scanned {
            if runningOrders[entry.goodsId] != nil {
                continue
            }
            do {
                let detail = try await orderRepository.fetchOrderDetail(
                    orderId: entry.orderId,
                    payToken: entry.payToken
                )
                // 订单状态未知（响应缺字段）不算终结，防误删。
                if let status = detail.orderStatus, PenguinLifeWasherOrderStatus.isTerminal(status) {
                    removeScannedIfUnchanged(entry)
                }
            } catch {
                // 服务端明确判非（订单不存在等）才移除；传输失败保留待下次。
                if penguinLifeBusinessMessageOrNull(error) != nil {
                    removeScannedIfUnchanged(entry)
                } else {
                    OperationTrace.failure(logger, error, "扫码洗衣机订单查询失败，保留登记待重试")
                }
            }
        }
    }

    /// 快照订单仍是当前登记才移除：同机重洗已更新订单引用（新单在跑）时跳过。
    private func removeScannedIfUnchanged(_ entry: PenguinLifeWasherScannedEntry) {
        let current = scannedStore.entries.first { $0.goodsId == entry.goodsId }
        if current?.orderId == entry.orderId {
            scannedStore.remove(goodsId: entry.goodsId)
        }
    }

    private struct RegisteredFetchOutcome: @unchecked Sendable {
        let entry: PenguinLifeWasherRunningOrderEntry
        let order: PenguinLifeWasherRunningOrder?
        let error: Error?
        var keepRegistration: Bool = false
        var pendingStatus: Int?
    }

    /// 登记订单：逐笔按订单号查询运行态与故障；终态或会话失效即移除登记。
    private func refreshRegisteredOrders() async -> [String: PenguinLifeWasherRunningOrder] {
        let registered = runningOrderStore.entries
        if registered.isEmpty {
            return [:]
        }
        let repository = orderRepository
        let outcomes = await withTaskGroup(of: RegisteredFetchOutcome.self) { group in
            for entry in registered {
                group.addTask {
                    do {
                        let detail = try await repository.fetchOrderDetail(
                            orderId: entry.orderId,
                            payToken: entry.payToken
                        )
                        // 订单状态未知或尚未终结（待支付/退款中）保留登记；仅终态移除。
                        guard let status = detail.orderStatus else {
                            return RegisteredFetchOutcome(
                                entry: entry,
                                order: nil,
                                error: nil,
                                keepRegistration: true
                            )
                        }
                        guard let order = detail.toWasherRunningOrder(goodsId: entry.goodsId) else {
                            return RegisteredFetchOutcome(
                                entry: entry,
                                order: nil,
                                error: nil,
                                keepRegistration: !PenguinLifeWasherOrderStatus.isTerminal(status),
                                pendingStatus: status
                            )
                        }
                        let enriched = await order.withFaultText { orderNo in
                            await repository.fetchFaultSolution(orderNo: orderNo, payToken: entry.payToken)
                        }
                        return RegisteredFetchOutcome(entry: entry, order: enriched, error: nil)
                    } catch {
                        return RegisteredFetchOutcome(entry: entry, order: nil, error: error)
                    }
                }
            }
            var results: [RegisteredFetchOutcome] = []
            for await outcome in group {
                results.append(outcome)
            }
            return results
        }
        var result: [String: PenguinLifeWasherRunningOrder] = [:]
        for outcome in outcomes {
            let entry = outcome.entry
            if let order = outcome.order {
                result[entry.goodsId] = order
                continue
            }
            if let error = outcome.error {
                // 传输失败保留登记待下次刷新重试；服务端明确判非（已完成 / 判非本单 / token 失效）才移除。
                let transport = penguinLifeBusinessMessageOrNull(error) == nil
                if transport {
                    OperationTrace.failure(logger, error, "登记订单状态查询失败，保留登记待重试")
                } else {
                    OperationTrace.failure(logger, error, "登记订单判定失效，移除登记")
                    runningOrderStore.remove(orderId: entry.orderId)
                }
            } else if outcome.keepRegistration {
                let status = outcome.pendingStatus.map(String.init) ?? "unknown"
                OperationTrace.event(
                    logger: logger,
                    action: "washer-register-nonterminal",
                    category: "process",
                    outcome: nil,
                    message: "登记订单尚未终结，保留登记待重试 orderId=\(entry.orderId) status=\(status)"
                )
            } else {
                runningOrderStore.remove(orderId: entry.orderId)
            }
        }
        return result
    }

    private static let pageSize = "30"
    private static let displayTagWashAndDry = "001"
}

private extension Result where Failure == Error {
    var failureError: Error? {
        if case .failure(let error) = self {
            return error
        }
        return nil
    }
}