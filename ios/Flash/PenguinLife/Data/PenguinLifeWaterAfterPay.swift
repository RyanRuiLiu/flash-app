import Foundation

private let waterAfterPayLogger = FlashLogger(name: "PenguinLifeWaterAfterPay")

/// 静默后付准备：后付渠道 →（可选）积分风控 → 添加渠道 → 定位检查。
/// 不调用 unlock。任一失败整段失败；定位需校验仅提示不拦截。
@MainActor
func runWaterAfterPayQuietPrep(
    deviceRepository: PenguinLifeDeviceRepository,
    facts: PenguinLifeDeviceSessionFacts,
    onNonFatalMessage: (String) -> Void
) async -> Result<PenguinLifeWaterQuietPrepOutcome, Error> {
    var afterPayFailure: Error?
    do {
        try await deviceRepository.fetchAfterPayChannels(imei: facts.imei, orgId: facts.orgId)
    } catch let error as CancellationError {
        return .failure(error)
    } catch {
        afterPayFailure = error
    }
    let usePointsInPromotions: Bool
    if afterPayFailure != nil {
        usePointsInPromotions = false
    } else if facts.usePointsDiscount {
        do {
            usePointsInPromotions = try await resolveUsePointsInPromotions(
                deviceRepository: deviceRepository,
                onNonFatalMessage: onNonFatalMessage
            )
        } catch is CancellationError {
            return .failure(CancellationError())
        } catch {
            usePointsInPromotions = false
        }
    } else {
        usePointsInPromotions = false
    }
    var addChannelFailure: Error?
    if afterPayFailure == nil {
        do {
            try await deviceRepository.addAfterPayChannel(method: afterPayChannelMethod)
        } catch let error as CancellationError {
            return .failure(error)
        } catch {
            addChannelFailure = error
        }
    }
    if let afterPayFailure {
        return .failure(afterPayFailure)
    }
    if let addChannelFailure {
        return .failure(addChannelFailure)
    }
    do {
        let needsLocation = try await deviceRepository.isCheckLocation(
            imei: facts.imei,
            orgId: facts.orgId
        )
        if needsLocation {
            onNonFatalMessage(locationCheckRequiredMessage)
        }
        return .success(PenguinLifeWaterQuietPrepOutcome(usePointsInPromotions: usePointsInPromotions))
    } catch {
        return .failure(error)
    }
}

@MainActor
private func resolveUsePointsInPromotions(
    deviceRepository: PenguinLifeDeviceRepository,
    onNonFatalMessage: (String) -> Void
) async throws -> Bool {
    do {
        let isRisk = try await deviceRepository.checkUserIsRisk()
        if isRisk {
            onNonFatalMessage(pointsRiskFallbackMessage)
            return false
        }
        return true
    } catch let error as CancellationError {
        throw error
    } catch {
        onNonFatalMessage(pointsCheckFailedMessage)
        return false
    }
}

private let afterPayChannelMethod = 15
private let locationCheckRequiredMessage = "需要位置校验"
private let pointsCheckFailedMessage = "积分检查失败，本次不使用积分"
private let pointsRiskFallbackMessage = "积分不可用，本次不使用积分"

private enum WaterSettlementConstants {
    static let creatingRetryMs: UInt64 = 1_500
    static let creatingMaxRetries = 10
    static let orderSyncPollMs: UInt64 = 1_000
    static let orderSyncMaxAttempts = 10
    static let orderStatusPaid = 2
    static let orderSyncSuccessCode = "0"
    static let settleFailed = "结算失败"
    static let settleSucceeded = "结算成功"
}

/// 后付结算步：creating（重试取 orderId）→ 已付或 order/sync 轮询至支付成功。
///
/// 仅向上抛出取消错误；其余失败经 `onFatalMessage` 收口并返回 false。
@MainActor
func runAfterPaySettlement(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    orderNo: String,
    onNonFatalMessage: (String) -> Void,
    onFatalMessage: (String) -> Void
) async throws -> Bool {
    let succeeded: Bool
    do {
        let creating = try await createAfterPayWithRetries(
            waterSyncRepository: waterSyncRepository,
            orderNo: orderNo
        )
        if creating.orderStatus == WaterSettlementConstants.orderStatusPaid {
            succeeded = true
        } else {
            let resolvedOrderNo = creating.orderNo.trimmedNonBlank == nil ? orderNo : creating.orderNo
            succeeded = try await pollOrderSyncUntilPaid(
                waterSyncRepository: waterSyncRepository,
                orderNo: resolvedOrderNo,
                payType: creating.payType
            )
        }
    } catch let error as CancellationError {
        throw error
    } catch {
        OperationTrace.failure(waterAfterPayLogger, error, "后付结算失败")
        onFatalMessage(WaterSettlementConstants.settleFailed)
        return false
    }
    if succeeded {
        onNonFatalMessage(WaterSettlementConstants.settleSucceeded)
    } else {
        onFatalMessage(WaterSettlementConstants.settleFailed)
    }
    return succeeded
}

private func createAfterPayWithRetries(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    orderNo: String
) async throws -> PenguinLifeAfterPayCreatingSnapshot {
    for attempt in 0..<WaterSettlementConstants.creatingMaxRetries {
        let snapshot = try await waterSyncRepository.createAfterPay(orderNo: orderNo)
        if snapshot.orderId.trimmedNonBlank != nil {
            return snapshot
        }
        if attempt < WaterSettlementConstants.creatingMaxRetries - 1 {
            try await Task.sleep(nanoseconds: WaterSettlementConstants.creatingRetryMs * 1_000_000)
        }
    }
    throw PenguinLifeError.network("creating 未返回 orderId")
}

private func pollOrderSyncUntilPaid(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    orderNo: String,
    payType: String
) async throws -> Bool {
    for attempt in 0..<WaterSettlementConstants.orderSyncMaxAttempts {
        do {
            let snapshot = try await waterSyncRepository.orderSync(orderNo: orderNo, payType: payType)
            if snapshot?.code == WaterSettlementConstants.orderSyncSuccessCode {
                return true
            }
        } catch let error as CancellationError {
            throw error
        } catch {
            OperationTrace.failure(waterAfterPayLogger, error, "orderSync 轮询失败")
        }
        if attempt < WaterSettlementConstants.orderSyncMaxAttempts - 1 {
            try await Task.sleep(nanoseconds: WaterSettlementConstants.orderSyncPollMs * 1_000_000)
        }
    }
    return false
}