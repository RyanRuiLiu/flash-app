import Combine
import Foundation

/// 设备格相位。
enum PenguinLifeDevicePhase: Equatable {
    /// 空闲：水滴图标 + 设备名，点击开阀。
    case idle
    /// 开水请求中：不可点。
    case starting
    /// 出水中：扫光底，点击结算。
    case running
    /// 停水 / 结算中：不可点。
    case stopping

    var traceName: String {
        switch self {
        case .idle: return "Idle"
        case .starting: return "Starting"
        case .running: return "Running"
        case .stopping: return "Stopping"
        }
    }
}

/// 开停编排（应用级）：相位跨页面保留，出水不因离开首页中断。
@MainActor
final class PenguinLifeDispenseController: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeDispenseController")
    private let deviceRepository: PenguinLifeDeviceRepository
    private let waterSyncRepository: PenguinLifeWaterSyncRepository

    private var jobs: [String: Task<Void, Never>] = [:]
    private var jobTokens: [String: UUID] = [:]
    /// 出水会话的 skuId（结算轮询用），准入成功即记录、结算完成移除。
    private var activeSkuIds: [String: String] = [:]

    /// 最近一次扫码放行的设备（内存态，杀进程即清；重扫同一台由准入 Resume 接管）。
    @Published private(set) var scannedDevice: PenguinLifeDevice?
    /// 各设备相位（缺省 idle）。
    @Published private(set) var phases: [String: PenguinLifeDevicePhase] = [:]

    init(
        deviceRepository: PenguinLifeDeviceRepository,
        waterSyncRepository: PenguinLifeWaterSyncRepository
    ) {
        self.deviceRepository = deviceRepository
        self.waterSyncRepository = waterSyncRepository
    }

    /// 扫码页放行后登记设备；卡片第一格即切为该设备相位展示。
    func registerScannedDevice(_ device: PenguinLifeDevice) {
        scannedDevice = device
    }

    /// 点击空闲设备格：准入 → 开阀 → 出水轮询。
    func start(device: PenguinLifeDevice, usePointsDiscount: Bool) {
        if jobs[device.goodsId] != nil {
            return
        }
        setPhase(goodsId: device.goodsId, phase: .starting)
        let goodsId = device.goodsId
        let token = UUID()
        jobTokens[goodsId] = token
        jobs[goodsId] = Task { [weak self] in
            guard let self else { return }
            OperationTrace.subEvent(self.logger, "water-open", nil, "water open start goodsId=\(goodsId)")
            do {
                try await self.runStart(device: device, usePointsDiscount: usePointsDiscount)
            } catch is CancellationError {
                // 停水取消由 stop 接管相位，此处不覆盖。
            } catch {
                OperationTrace.failure(self.logger, error, "water open failed goodsId=\(goodsId)")
            }
            self.finishJob(goodsId: goodsId, token: token)
        }
    }

    /// 点击出水中设备格：结束用水 → 结算。
    func stop(goodsId: String) {
        guard let running = jobs[goodsId] else { return }
        running.cancel()
        let skuId = activeSkuIds.removeValue(forKey: goodsId)
        setPhase(goodsId: goodsId, phase: .stopping)
        let token = UUID()
        jobTokens[goodsId] = token
        jobs[goodsId] = Task { [weak self] in
            guard let self else { return }
            OperationTrace.subEvent(self.logger, "water-stop", nil, "water stop start goodsId=\(goodsId)")
            do {
                try await self.runStop(goodsId: goodsId, skuId: skuId)
            } catch is CancellationError {
                // 停水任务被取消时结算链中断：相位必须离开 Stopping，否则该格不可恢复。
                self.setPhase(goodsId: goodsId, phase: .idle)
            } catch {
                OperationTrace.failure(self.logger, error, "water stop failed goodsId=\(goodsId)")
            }
            self.finishJob(goodsId: goodsId, token: token)
        }
    }

    private func finishJob(goodsId: String, token: UUID) {
        guard jobTokens[goodsId] == token else { return }
        jobs.removeValue(forKey: goodsId)
        jobTokens.removeValue(forKey: goodsId)
    }

    private func setPhase(goodsId: String, phase: PenguinLifeDevicePhase) {
        phases[goodsId] = phase
        OperationTrace.subEvent(
            logger,
            "water-phase",
            nil,
            "phase changed goodsId=\(goodsId) phase=\(phase.traceName)"
        )
    }

    private func message(_ text: String) {
        FlashToastCenter.shared.show(text)
    }

    private func fatal(goodsId: String, text: String) {
        OperationTrace.failure(logger, nil, "water operation failed goodsId=\(goodsId) reason=\(text)")
        message(text)
        setPhase(goodsId: goodsId, phase: .idle)
    }

    private func runStart(device: PenguinLifeDevice, usePointsDiscount: Bool) async throws {
        let goodsId = device.goodsId
        let facts: PenguinLifeDeviceSessionFacts
        do {
            facts = try await runDispenseAdmission(
                deviceRepository: deviceRepository,
                waterSyncRepository: waterSyncRepository,
                device: device,
                usePointsDiscount: usePointsDiscount
            )
        } catch let error as CancellationError {
            throw error
        } catch let error as PenguinLifeAdmissionBlockedError {
            fatal(goodsId: goodsId, text: error.message)
            return
        } catch {
            OperationTrace.failure(logger, error, "开阀准入意外失败")
            fatal(goodsId: goodsId, text: penguinLifeUserMessage(error))
            return
        }
        activeSkuIds[goodsId] = facts.skuId
        // 非预设饮水机格子名以 details 官方名刷新（扫码时只有品类名，多台无法区分）。
        if let scanned = scannedDevice,
           scanned.goodsId == goodsId,
           facts.displayName.trimmedNonBlank != nil {
            scannedDevice = PenguinLifeDevice(goodsId: scanned.goodsId, name: facts.displayName)
        }
        let orderNo: String
        if facts.admissionMode == .resume {
            orderNo = ""
        } else {
            guard let fresh = try await runFreshUnlock(facts: facts) else {
                activeSkuIds.removeValue(forKey: goodsId)
                return
            }
            orderNo = fresh.orderNo
        }
        setPhase(goodsId: goodsId, phase: .running)
        OperationTrace.outcome(logger, "success", "water open ready goodsId=\(goodsId)")
        try await pollUntilSettled(
            goodsId: goodsId,
            skuId: facts.skuId,
            orderNo: orderNo,
            alreadyInStoppingPhase: false
        )
    }

    private func runFreshUnlock(facts: PenguinLifeDeviceSessionFacts) async throws -> PenguinLifeWaterUnlockSnapshot? {
        let prep = await runWaterAfterPayQuietPrep(
            deviceRepository: deviceRepository,
            facts: facts,
            onNonFatalMessage: { [weak self] text in self?.message(text) }
        )
        let unlock: PenguinLifeWaterUnlockSnapshot?
        switch prep {
        case .failure(let error):
            if error is CancellationError {
                throw CancellationError()
            }
            OperationTrace.failure(logger, error, "后付静默预检失败")
            fatal(goodsId: facts.goodsId, text: penguinLifeUserMessage(error))
            unlock = nil
        case .success(let outcome):
            unlock = try await runUnlock(
                facts: facts,
                usePointsInPromotions: outcome.usePointsInPromotions
            )
        }
        guard let unlock else { return nil }
        OperationTrace.subEvent(
            logger,
            "water-open",
            nil,
            "water unlock prepared orderNo=\(unlock.orderNo) msgId=\(unlock.msgId)"
        )
        let acknowledged = await waterSyncRepository.awaitMsgSyncAck(msgId: unlock.msgId)
        if Task.isCancelled { throw CancellationError() }
        guard acknowledged else {
            OperationTrace.failure(logger, nil, "water msg sync timeout msgId=\(unlock.msgId)")
            fatal(goodsId: facts.goodsId, text: deviceResponseTimeoutMessage)
            return nil
        }
        OperationTrace.subEvent(logger, "water-open", nil, "water msg sync ack msgId=\(unlock.msgId)")
        return unlock
    }

    private func runUnlock(
        facts: PenguinLifeDeviceSessionFacts,
        usePointsInPromotions: Bool
    ) async throws -> PenguinLifeWaterUnlockSnapshot? {
        do {
            return try await waterSyncRepository.unlock(
                request: PenguinLifeWaterUnlockRequest(
                    skuId: facts.skuId,
                    imei: facts.imei,
                    lat: facts.lat,
                    lng: facts.lng,
                    promotionsJson: buildWaterUnlockPromotionsJson(usePointsInPromotions: usePointsInPromotions)
                )
            )
        } catch let error as CancellationError {
            throw error
        } catch {
            OperationTrace.failure(logger, error, "开阀失败")
            fatal(goodsId: facts.goodsId, text: penguinLifeUserMessage(error))
            return nil
        }
    }

    private func runStop(goodsId: String, skuId: String?) async throws {
        do {
            try await waterSyncRepository.endWater(goodsId: goodsId)
        } catch let error as CancellationError {
            throw error
        } catch {
            OperationTrace.failure(logger, error, "结束用水失败")
            fatal(
                goodsId: goodsId,
                text: penguinLifeBusinessMessageOrNull(error) ?? settleFailedMessage
            )
            return
        }
        if let skuId {
            try await pollUntilSettled(
                goodsId: goodsId,
                skuId: skuId,
                orderNo: "",
                alreadyInStoppingPhase: true
            )
        } else {
            setPhase(goodsId: goodsId, phase: .idle)
            OperationTrace.outcome(logger, "success", "water stop finished goodsId=\(goodsId)")
        }
    }

    private func pollUntilSettled(
        goodsId: String,
        skuId: String,
        orderNo: String,
        alreadyInStoppingPhase: Bool
    ) async throws {
        while true {
            try Task.checkCancellation()
            let snapshot: PenguinLifeWaterSyncSnapshot?
            do {
                snapshot = try await waterSyncRepository.waterSync(skuId: skuId)
            } catch let error as CancellationError {
                throw error
            } catch {
                OperationTrace.failure(logger, error, "出水轮询失败")
                fatal(goodsId: goodsId, text: penguinLifeUserMessage(error))
                return
            }
            let settled = try await handlePollDecision(
                goodsId: goodsId,
                snapshot: snapshot,
                orderNo: orderNo,
                alreadyInStoppingPhase: alreadyInStoppingPhase
            )
            if settled {
                return
            }
        }
    }

    private func handlePollDecision(
        goodsId: String,
        snapshot: PenguinLifeWaterSyncSnapshot?,
        orderNo: String,
        alreadyInStoppingPhase: Bool
    ) async throws -> Bool {
        switch evaluateWaterSyncPoll(snapshot) {
        case .continueImmediate:
            // 空快照时短暂退避，避免服务端连续返回空载荷时形成无间隔轮询。
            try await Task.sleep(nanoseconds: Self.waterSyncNullRetryMs * 1_000_000)
            return false
        case .continueAfterDelay:
            try await Task.sleep(nanoseconds: Self.waterSyncPollMs * 1_000_000)
            return false
        case .usageEnded:
            message(usageEndedMessage)
            OperationTrace.outcome(logger, "success", "water usage ended goodsId=\(goodsId)")
            setPhase(goodsId: goodsId, phase: .idle)
            return true
        case .readyToSettle(let decisionOrderNo):
            if !alreadyInStoppingPhase {
                setPhase(goodsId: goodsId, phase: .stopping)
            }
            let settleOrderNo = decisionOrderNo.trimmedNonBlank == nil ? orderNo : decisionOrderNo
            OperationTrace.subEvent(logger, "water-settle", nil, "water settle start orderNo=\(settleOrderNo)")
            let succeeded = try await runAfterPaySettlement(
                waterSyncRepository: waterSyncRepository,
                orderNo: settleOrderNo,
                onNonFatalMessage: { [weak self] text in self?.message(text) },
                onFatalMessage: { [weak self] text in
                    guard let self else { return }
                    self.fatal(goodsId: goodsId, text: text)
                }
            )
            if succeeded {
                OperationTrace.outcome(
                    logger,
                    "success",
                    "water settle finished goodsId=\(goodsId) orderNo=\(settleOrderNo)"
                )
                setPhase(goodsId: goodsId, phase: .idle)
            }
            return true
        case .deviceFault:
            fatal(goodsId: goodsId, text: deviceFaultMessage)
            return true
        }
    }

    private static let waterSyncPollMs: UInt64 = 1_500
    private static let waterSyncNullRetryMs: UInt64 = 300
    private let settleFailedMessage = "结算失败"
    private let usageEndedMessage = "使用结束"
    private let deviceFaultMessage = "设备故障"
    private let deviceResponseTimeoutMessage = "设备响应超时"
}