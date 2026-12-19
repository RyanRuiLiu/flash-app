import Foundation

/// 支付宝 SDK 网关：经官方 `AlipaySDK-iOS` 调起支付宝 App，回跳结果经 `handleOpenURL` 交由 SDK 解析。
final class PenguinLifeAlipayGateway: PenguinLifeWasherPaymentGateway {
    static let shared = PenguinLifeAlipayGateway()

    private struct PendingPayment {
        let id: UUID
        let continuation: CheckedContinuation<PenguinLifeWasherPaymentResult, Never>
    }

    private let logger = FlashLogger(name: "PenguinLifeAlipayGateway")
    private let lock = NSLock()
    private var pending: PendingPayment?
    private var activeIds = Set<UUID>()
    private var cancelledBeforeRegister = Set<UUID>()
    private let scheme: String

    init(scheme: String = "flash") {
        self.scheme = scheme
    }

    func pay(orderInfo: String) async -> PenguinLifeWasherPaymentResult {
        if orderInfo.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return .failed(message: "支付参数为空")
        }
        OperationTrace.subEvent(logger, "alipay-pay", nil, "alipay payment started")
        let paymentId = UUID()
        lock.lock()
        activeIds.insert(paymentId)
        lock.unlock()
        return await withTaskCancellationHandler {
            return await withCheckedContinuation { continuation in
                lock.lock()
                if cancelledBeforeRegister.remove(paymentId) != nil || Task.isCancelled {
                    activeIds.remove(paymentId)
                    lock.unlock()
                    continuation.resume(returning: .cancelled)
                    return
                }
                let previous = pending
                if let previous {
                    activeIds.remove(previous.id)
                    cancelledBeforeRegister.remove(previous.id)
                }
                pending = PendingPayment(id: paymentId, continuation: continuation)
                lock.unlock()
                if let previous {
                    previous.continuation.resume(
                        returning: .failed(message: "支付请求已被新的支付请求取代")
                    )
                }
                DispatchQueue.main.async { [weak self] in
                    guard let self else { return }
                    guard self.isPending(id: paymentId) else { return }
                    guard let service = AlipaySDK.defaultService() else {
                        self.finishRawResult(nil, expectedId: paymentId)
                        return
                    }
                    service.payOrder(orderInfo, fromScheme: self.scheme) { [weak self] resultDic in
                        self?.finishRawResult(resultDic, expectedId: paymentId)
                    }
                }
            }
        } onCancel: { [weak self] in
            self?.cancelPending(id: paymentId)
        }
    }

    /// 处理支付宝回跳 URL；经 SDK 解析后回传支付结果。
    @discardableResult
    func handleOpenURL(_ url: URL) -> Bool {
        guard let service = AlipaySDK.defaultService() else { return false }
        service.processOrder(withPaymentResult: url) { [weak self] resultDic in
            self?.finishRawResult(resultDic)
        }
        return true
    }

    /// 解析支付宝 SDK 结果字典（`resultStatus` / `memo`）。
    static func parseAlipayResult(_ result: [AnyHashable: Any]?) -> PenguinLifeWasherPaymentResult {
        parseAlipayStatus(
            status: result?["resultStatus"] as? String,
            memo: result?["memo"] as? String
        )
    }

    static func parseAlipayStatus(status: String?, memo: String?) -> PenguinLifeWasherPaymentResult {
        switch status {
        case "9000":
            return .success
        case "6001":
            return .cancelled
        default:
            let trimmedMemo = memo?.trimmingCharacters(in: .whitespacesAndNewlines)
            if let trimmedMemo, !trimmedMemo.isEmpty {
                return .failed(message: trimmedMemo)
            }
            return .failed(message: nil)
        }
    }

    private func isPending(id: UUID) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return pending?.id == id
    }

    private func cancelPending(id: UUID) {
        lock.lock()
        guard let current = pending, current.id == id else {
            if activeIds.contains(id) {
                cancelledBeforeRegister.insert(id)
            }
            lock.unlock()
            return
        }
        pending = nil
        activeIds.remove(id)
        cancelledBeforeRegister.remove(id)
        lock.unlock()
        OperationTrace.subEvent(logger, "alipay-pay", "unknown", "alipay payment cancelled by task")
        current.continuation.resume(returning: .cancelled)
    }

    private func finishRawResult(_ resultDic: [AnyHashable: Any]?, expectedId: UUID? = nil) {
        let paymentResult = Self.parseAlipayResult(resultDic)
        lock.lock()
        guard let current = pending, expectedId == nil || current.id == expectedId else {
            lock.unlock()
            return
        }
        pending = nil
        activeIds.remove(current.id)
        cancelledBeforeRegister.remove(current.id)
        lock.unlock()
        switch paymentResult {
        case .success:
            OperationTrace.subEvent(logger, "alipay-pay", "success", "alipay payment succeeded")
        case .cancelled:
            OperationTrace.subEvent(logger, "alipay-pay", "unknown", "alipay payment cancelled")
        case .failed(let message):
            OperationTrace.subEvent(
                logger,
                "alipay-pay",
                "failure",
                "alipay payment failed: \(message ?? "")"
            )
        }
        current.continuation.resume(returning: paymentResult)
    }
}