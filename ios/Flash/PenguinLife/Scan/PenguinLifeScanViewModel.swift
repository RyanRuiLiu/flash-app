import Combine
import Foundation

/// 扫码放行结果；由页面导航一次消费。
enum PenguinLifeScanOutcome: Equatable {
    /// 洗衣机：进选程序页下单。
    case openWasher(goodsId: String, deviceName: String)
    /// 饮水机：已触发首页对应设备格开阀，返回首页。
    case navigateHome
}

/// 扫码页固定文案。
enum PenguinLifeScanScreenCopy {
    static let scanGuide = "对准设备二维码"
    static let cameraPermissionHint = "需要相机权限才能扫码，点按此处授权"
    static let cameraPermissionSettingsHint = "相机权限已关闭，点按前往系统设置开启"
    static let unsupportedQr = "暂不支持此二维码类型"
    static let unsupportedDevice = "暂不支持此设备类型"
    static let torchOnContentDescription = "关闭闪光灯"
    static let torchOffContentDescription = "开启闪光灯"
}

/// 扫码页界面状态源：权限 / 取景提示 / 识别→放行。
@MainActor
final class PenguinLifeScanViewModel: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeScanViewModel")
    private let deviceRepository: PenguinLifeDeviceRepository
    private let dispenseController: PenguinLifeDispenseController
    private let devicePreferences: PenguinLifeDevicePreferences

    /// 取景区瞬时提示（2.5 秒自动消退）。
    @Published private(set) var liveTip: String?
    /// 成功放行结果；页面导航消费后复位。
    @Published private(set) var pendingOutcome: PenguinLifeScanOutcome?

    private var liveTipClearTask: Task<Void, Never>?
    private var lastAcceptedValue: String?
    private var lastAcceptedAtMs: Int64 = 0
    private var lastDedupLogAtMs: Int64 = 0
    /// 识别在途守卫：识别期间帧回调直接忽略（单槽语义，防速扫双开）。
    private var resolveInFlight = false
    /// 已导航放行的码值：消费后同码不再自动放行（返回扫码页时相机仍对准旧码不重进）。
    private var navigatedPayloadValue: String?

    init(
        deviceRepository: PenguinLifeDeviceRepository,
        dispenseController: PenguinLifeDispenseController,
        devicePreferences: PenguinLifeDevicePreferences
    ) {
        self.deviceRepository = deviceRepository
        self.dispenseController = dispenseController
        self.devicePreferences = devicePreferences
    }

    /// 成功放行结果已消费（导航后复位，并记住码值防同码自动重放）。
    func onScannedConsumed() {
        navigatedPayloadValue = lastAcceptedValue
        pendingOutcome = nil
    }

    /// 逐帧二维码回调：解析 → 去重 → 识别 → 按品类放行。
    func onBarcodeRawValue(_ rawValue: String) {
        guard let payload = PenguinLifeScanQrParser.parse(rawValue: rawValue) else {
            showLiveTip(PenguinLifeScanScreenCopy.unsupportedQr)
            OperationTrace.event(
                logger: logger,
                action: "scan-decode",
                category: "process",
                outcome: "failure",
                message: "unsupported qr payload"
            )
            return
        }
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let skip =
            payload.value == navigatedPayloadValue
            || (payload.value == lastAcceptedValue && now - lastAcceptedAtMs < Self.dedupWindowMs)
            || resolveInFlight
        if skip {
            if now - lastDedupLogAtMs >= Self.dedupWindowMs {
                lastDedupLogAtMs = now
                OperationTrace.event(
                    logger: logger,
                    action: "scan-dedup",
                    category: "process",
                    outcome: nil,
                    message: "duplicate qr ignored"
                )
            }
            return
        }
        lastAcceptedValue = payload.value
        lastAcceptedAtMs = now
        resolveInFlight = true
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "scan-resolve") {
                    try await self.resolvePayload(payload)
                }
            } catch {
                // 错误已在操作内记录
            }
            self.resolveInFlight = false
        }
    }

    private func resolvePayload(_ payload: PenguinLifeScanQrPayload) async throws {
        do {
            let scanV2 = try await deviceRepository.fetchScanV2(
                idTypeKey: payload.idType.queryKey,
                idValue: payload.value
            )
            if scanV2.categoryCode == washerCategoryCode {
                let preset = PenguinLifeWasherDevices.all.first { $0.goodsId == scanV2.goodsId }
                pendingOutcome = .openWasher(
                    goodsId: scanV2.goodsId,
                    deviceName: preset?.name ?? washerDisplayName(scanV2.categoryName)
                )
                OperationTrace.outcome(
                    logger,
                    "success",
                    "scan resolved washer goodsId=\(scanV2.goodsId)"
                )
            } else if scanV2.isWaterDispenser {
                let preset = PenguinLifeDevices.all.first { $0.goodsId == scanV2.goodsId }
                let device = preset ?? PenguinLifeDevice(
                    goodsId: scanV2.goodsId,
                    name: waterDisplayName(scanV2.categoryName)
                )
                if preset == nil {
                    dispenseController.registerScannedDevice(device)
                }
                dispenseController.start(
                    device: device,
                    usePointsDiscount: devicePreferences.usePointsDiscount
                )
                pendingOutcome = .navigateHome
                OperationTrace.outcome(
                    logger,
                    "success",
                    "scan resolved water goodsId=\(scanV2.goodsId)"
                )
            } else {
                showLiveTip(PenguinLifeScanScreenCopy.unsupportedDevice)
                OperationTrace.failure(logger, nil, "unsupported device type goodsId=\(scanV2.goodsId)")
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            showLiveTip(penguinLifeUserMessage(error))
            OperationTrace.failure(logger, error, "scan resolve failed")
        }
    }

    private func washerDisplayName(_ categoryName: String?) -> String {
        let trimmed = (categoryName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? Self.washerNameFallback : trimmed
    }

    private func waterDisplayName(_ categoryName: String?) -> String {
        let trimmed = (categoryName ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? Self.waterNameFallback : trimmed
    }

    private func showLiveTip(_ message: String) {
        liveTip = message
        liveTipClearTask?.cancel()
        liveTipClearTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(Self.liveTipVisibleMs) * 1_000_000)
            guard !Task.isCancelled else { return }
            if self?.liveTip == message {
                self?.liveTip = nil
            }
        }
    }

    private static let washerNameFallback = "洗衣机"
    private static let waterNameFallback = "饮水机"
    private static let dedupWindowMs: Int64 = 2_000
    private static let liveTipVisibleMs = 2_500
}