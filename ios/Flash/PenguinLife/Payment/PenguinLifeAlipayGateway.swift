import Foundation

/// 支付宝 SDK 网关：经官方 `AlipaySDK-iOS` 调起支付宝 App，回跳结果经 `handleOpenURL` 交由 SDK 解析。
final class PenguinLifeAlipayGateway: PenguinLifeWasherPaymentGateway {
    static let shared = PenguinLifeAlipayGateway()

    private let logger = FlashLogger(name: "PenguinLifeAlipayGateway")
    private let lock = NSLock()
    private var pending: CheckedContinuation<PenguinLifeWasherPaymentResult, Never>?
    private let scheme: String

    init(scheme: String = "flash") {
        self.scheme = scheme
    }

    func pay(orderInfo: String) async -> PenguinLifeWasherPaymentResult {
        if orderInfo.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return .failed(message: "支付参数为空")
        }
        OperationTrace.subEvent(logger, "alipay-pay", nil, "alipay payment started")
        return await withCheckedContinuation { continuation in
            lock.lock()
            pending = continuation
            lock.unlock()
            DispatchQueue.main.async { [weak self] in
                guard let self else { return }
                guard let service = AlipaySDK.defaultService() else {
                    self.finishRawResult(nil)
                    return
                }
                service.payOrder(orderInfo, fromScheme: self.scheme) { [weak self] resultDic in
                    self?.finishRawResult(resultDic)
                }
            }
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

    private func finishRawResult(_ resultDic: [AnyHashable: Any]?) {
        let paymentResult = Self.parseAlipayResult(resultDic)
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
        lock.lock()
        let continuation = pending
        pending = nil
        lock.unlock()
        continuation?.resume(returning: paymentResult)
    }
}