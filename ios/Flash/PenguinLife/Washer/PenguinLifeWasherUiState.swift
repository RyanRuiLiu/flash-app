import Foundation

/// 选程序页的展示相位。
enum PenguinLifeWasherPhase: Equatable {
    case loading
    case selecting
    case checkingDevice
    case creatingOrder
    case paying
    case pollingPayStatus
    case starting
    case loadingOrderDetail
    case running
    case completed
    case failed
}

/// 选程序页用户操作。
enum PenguinLifeWasherAction: Equatable {
    case selectSku(skuId: String)
    case toggleAttach(attachSkuId: String)
    case confirm
    /// 比价失败后仅重新测价，不建单。
    case retryPrice
}

/// 选程序页 UI 状态。
struct PenguinLifeWasherUiState: Equatable {
    var phase: PenguinLifeWasherPhase = .loading
    var goodsId: String = ""
    var deviceName: String = ""
    var device: PenguinLifeWasherDevice?
    var skus: [PenguinLifeWasherSku] = []
    var attachItems: [PenguinLifeWasherAttachItem] = []
    var selectedSkuId: String?
    var selectedAttachSkuIds: Set<String> = []
    var preview: PenguinLifeWasherPreview?
    var estimatedPrice: String?
    var priceLoading: Bool = false
    /// 多账号比价进行中：按钮显示进度与当前最低价。
    var compareRunning: Bool = false
    var compareIndex: Int = 0
    var compareTotal: Int = 0
    /// 比价全部失败且无价格：按钮提示重新获取价格。
    var priceFailed: Bool = false
    /// 已建单未支付：按钮动作是继续支付。
    var hasPendingOrder: Bool = false
    /// 点击后、进入前台忙态前的提交文案。
    var submittingLabel: String?
    var errorMessage: String?
    var busyLabel: String?
    var canSubmit: Bool = false
    /// 设备维护公告（服务端下发，空串不展示）。
    var announcement: String = ""

    var selectedSku: PenguinLifeWasherSku? {
        skus.first { $0.skuId == selectedSkuId }
    }
}

/// 底部主按钮的文案/可用态/动作/加载态。
struct PenguinLifeWasherPrimaryAction: Equatable {
    let label: String?
    let enabled: Bool
    let action: PenguinLifeWasherAction?
    let loading: Bool

    init(label: String?, enabled: Bool, action: PenguinLifeWasherAction?, loading: Bool = false) {
        self.label = label
        self.enabled = enabled
        self.action = action
        self.loading = loading
    }
}

private let nonBusyPhases: Set<PenguinLifeWasherPhase> = [.selecting, .failed, .loading]

/// 底部主按钮唯一推导；Screen 只消费，不再重复推导文案。失败不提供重试按钮。
func penguinLifeWasherPrimaryAction(uiState: PenguinLifeWasherUiState) -> PenguinLifeWasherPrimaryAction {
    let isBusy = !nonBusyPhases.contains(uiState.phase)
    switch uiState.phase {
    case .loading, .running, .completed, .failed:
        return PenguinLifeWasherPrimaryAction(label: nil, enabled: false, action: nil)
    default:
        break
    }
    if isBusy {
        return PenguinLifeWasherPrimaryAction(label: uiState.busyLabel ?? "处理中…", enabled: false, action: nil)
    }
    if let submittingLabel = uiState.submittingLabel {
        return PenguinLifeWasherPrimaryAction(label: submittingLabel, enabled: false, action: nil)
    }
    let comparePrice = uiState.preview?.realPrice
    if uiState.compareRunning {
        let price = comparePrice ?? uiState.estimatedPrice
        let base = "比价中（\(uiState.compareIndex)/\(uiState.compareTotal)）"
        let label = price.map { "\(base) · ¥\($0)" } ?? base
        return PenguinLifeWasherPrimaryAction(
            label: label,
            enabled: uiState.canSubmit,
            action: .confirm
        )
    }
    if uiState.priceFailed && comparePrice == nil {
        return PenguinLifeWasherPrimaryAction(
            label: "重新获取价格",
            enabled: uiState.canSubmit,
            action: .retryPrice
        )
    }
    // 服务端净价优先，本地估算即时占位（测算中随转圈提示）。
    let price = comparePrice ?? uiState.estimatedPrice
    let label: String
    if uiState.hasPendingOrder && price != nil {
        label = "继续支付 · ¥\(price!)"
    } else if uiState.hasPendingOrder {
        label = "继续支付"
    } else if price != nil {
        label = "确认下单 · ¥\(price!)"
    } else {
        label = "确认下单"
    }
    return PenguinLifeWasherPrimaryAction(
        label: label,
        enabled: uiState.canSubmit,
        action: .confirm,
        loading: uiState.priceLoading
    )
}

/// 将状态机状态映射为页面状态。
func penguinLifeWasherUiState(from state: PenguinLifeWasherSessionState) -> PenguinLifeWasherUiState {
    switch state {
    case .idle:
        return PenguinLifeWasherUiState()
    case .loadingDevice(let goodsId, let deviceName):
        return PenguinLifeWasherUiState(goodsId: goodsId, deviceName: deviceName)
    case .selectingSku(let session, let errorMessage, let priceLoading, let compareRunning, let compareIndex, let compareTotal, let priceFailed, let submittingLabel):
        return PenguinLifeWasherUiState(
            phase: .selecting,
            goodsId: session.goodsId,
            deviceName: session.deviceName,
            device: session.device,
            skus: session.skus,
            attachItems: session.attachItems,
            selectedSkuId: session.selectedSkuId,
            selectedAttachSkuIds: session.selectedAttachSkuIds,
            preview: session.preview,
            estimatedPrice: session.estimatedPrice,
            priceLoading: priceLoading,
            compareRunning: compareRunning,
            compareIndex: compareIndex,
            compareTotal: compareTotal,
            priceFailed: priceFailed,
            hasPendingOrder: session.createdOrder != nil,
            submittingLabel: submittingLabel,
            errorMessage: errorMessage,
            canSubmit: session.selectedSkuId != nil,
            announcement: (session.device.announcementContent ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        )
    case .checkingDevice(let session):
        return baseBusy(session, phase: .checkingDevice, busyLabel: "检查设备中…")
    case .checkingLocation(let session):
        return baseBusy(session, phase: .checkingDevice, busyLabel: "检查定位要求中…")
    case .creatingOrder(let session):
        return baseBusy(session, phase: .creatingOrder, busyLabel: "创建订单中…")
    case .paying(let session, _):
        return baseBusy(session, phase: .paying, busyLabel: "等待支付结果…")
    case .payingBalance(let session):
        return baseBusy(session, phase: .paying, busyLabel: "余额支付中…")
    case .pollingPayStatus(let session):
        return baseBusy(session, phase: .pollingPayStatus, busyLabel: "确认支付结果…")
    case .starting(let session):
        return baseBusy(session, phase: .starting, busyLabel: "启动设备中…")
    case .loadingOrderDetail(let session):
        return baseBusy(session, phase: .loadingOrderDetail, busyLabel: "加载订单状态…")
    case .running(let session, _, _):
        return PenguinLifeWasherUiState(
            phase: .running,
            goodsId: session.goodsId,
            deviceName: session.deviceName,
            device: session.device,
            skus: session.skus,
            attachItems: session.attachItems,
            selectedSkuId: session.selectedSkuId,
            selectedAttachSkuIds: session.selectedAttachSkuIds,
            estimatedPrice: session.estimatedPrice
        )
    case .completed(let session, _):
        return PenguinLifeWasherUiState(
            phase: .completed,
            goodsId: session.goodsId,
            deviceName: session.deviceName,
            device: session.device,
            skus: session.skus,
            attachItems: session.attachItems
        )
    case .failed(let session, let message):
        return PenguinLifeWasherUiState(
            phase: .failed,
            goodsId: session?.goodsId ?? "",
            deviceName: session?.deviceName ?? "",
            device: session?.device,
            skus: session?.skus ?? [],
            attachItems: session?.attachItems ?? [],
            selectedSkuId: session?.selectedSkuId,
            selectedAttachSkuIds: session?.selectedAttachSkuIds ?? [],
            estimatedPrice: session?.estimatedPrice,
            // 有设备内容（表单可见）的失败走 Toast 反馈；仅整页无内容时在页面显示。
            errorMessage: session?.device == nil ? message : nil
        )
    }
}

/// 状态机 message → 一次性操作反馈（Toast 通道）；页面级失败（无设备内容）返回 nil。
func penguinLifeWasherFeedback(from state: PenguinLifeWasherSessionState) -> String? {
    switch state {
    case .selectingSku(_, let errorMessage, _, _, _, _, _, _):
        return errorMessage
    case .failed:
        return nil
    case .running(_, _, let message):
        return message ?? PenguinLifeWasherSessionCopy.washerStarted
    case .completed:
        return PenguinLifeWasherSessionCopy.washerDone
    default:
        return nil
    }
}

private func baseBusy(
    _ session: PenguinLifeWasherSession,
    phase: PenguinLifeWasherPhase,
    busyLabel: String
) -> PenguinLifeWasherUiState {
    PenguinLifeWasherUiState(
        phase: phase,
        goodsId: session.goodsId,
        deviceName: session.deviceName,
        device: session.device,
        skus: session.skus,
        attachItems: session.attachItems,
        selectedSkuId: session.selectedSkuId,
        selectedAttachSkuIds: session.selectedAttachSkuIds,
        estimatedPrice: session.estimatedPrice,
        busyLabel: busyLabel
    )
}