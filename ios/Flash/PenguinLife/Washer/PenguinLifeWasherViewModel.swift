import Combine
import Foundation

/// 洗衣机选程序 ViewModel；协调器管状态，页面只做映射与动作转发。
@MainActor
final class PenguinLifeWasherViewModel: ObservableObject {
    private let coordinator: PenguinLifeWasherSessionCoordinator
    private let scannedStore: PenguinLifeWasherScannedStore

    /// 页面状态。
    @Published private(set) var uiState = PenguinLifeWasherUiState()

    /// 已在本页启动的 goodsId；nil = 未启动。
    /// 协调器是单例（活过页面），新页面订阅首帧会拿到上页残留状态——启动前一律以加载态呈现。
    private var startedGoodsId: String?
    /// 最近一次已处理的操作反馈，用于去重（等价于 distinctUntilChanged）。
    private var lastFeedback: String?
    private var cancellables = Set<AnyCancellable>()

    init(
        coordinator: PenguinLifeWasherSessionCoordinator,
        scannedStore: PenguinLifeWasherScannedStore
    ) {
        self.coordinator = coordinator
        self.scannedStore = scannedStore
        coordinator.$state
            .sink { [weak self] state in
                self?.handleState(state)
            }
            .store(in: &cancellables)
    }

    private func handleState(_ state: PenguinLifeWasherSessionState) {
        let mapped = penguinLifeWasherUiState(from: state)
        if !mapped.goodsId.isEmpty && startedGoodsId != mapped.goodsId {
            uiState = PenguinLifeWasherUiState()
        } else {
            uiState = mapped
        }
        let feedback: String? =
            if !mapped.goodsId.isEmpty && startedGoodsId != mapped.goodsId {
                nil
            } else {
                penguinLifeWasherFeedback(from: state)
            }
        if feedback != lastFeedback {
            lastFeedback = feedback
            if let feedback {
                FlashToastCenter.shared.show(feedback)
            }
        }
        // 支付成功即登记扫码洗衣机（Running = 已支付且设备已启动）：
        // 预设机主页卡常驻不登记；登记携带订单引用供卡片判终结，同机重洗更新。
        if case .running(let session, _, _) = state,
           !PenguinLifeWasherDevices.all.contains(where: { $0.goodsId == session.goodsId }),
           let orderId = session.detailOrderId {
            scannedStore.register(
                PenguinLifeWasherScannedEntry(
                    goodsId: session.goodsId,
                    name: session.deviceName,
                    orderId: orderId,
                    payToken: session.payToken,
                    createdAt: penguinLifeNowEpochMs()
                )
            )
        }
    }

    /// 页面消失：停止后台比价/测价，避免离页后继续请求。
    func onDisappear() {
        coordinator.cancelPriceJob()
    }

    /// 进入页面时加载设备、SKU 与附加商品；同 goodsId 只加载一次设备。
    func start(goodsId: String, deviceName: String) {
        if startedGoodsId == goodsId {
            return
        }
        coordinator.start(goodsId: goodsId, imei: "", deviceName: deviceName)
        startedGoodsId = goodsId
        let mapped = penguinLifeWasherUiState(from: coordinator.state)
        uiState = mapped.goodsId.isEmpty || startedGoodsId == mapped.goodsId ? mapped : PenguinLifeWasherUiState()
    }

    /// 处理页面操作。
    func onAction(_ action: PenguinLifeWasherAction) {
        switch action {
        case .selectSku(let skuId):
            coordinator.selectSku(skuId: skuId)
        case .toggleAttach(let attachSkuId):
            coordinator.toggleAttach(attachSkuId: attachSkuId)
        case .confirm:
            coordinator.confirmAndPay()
        case .retryPrice:
            coordinator.retryPrice()
        }
    }
}