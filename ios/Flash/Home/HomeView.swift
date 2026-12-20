import SwiftUI

/// 首页：余额卡 + 喝水记录卡 + 洗衣机状态卡 + 设备控制卡 + 浴室状态卡。
struct HomeView: View {
    @Environment(\.scenePhase) private var scenePhase
    @ObservedObject var balanceCardViewModel: PenguinLifeBalanceCardViewModel
    @ObservedObject var waterCardViewModel: PenguinLifeWaterCardViewModel
    @ObservedObject var cardViewModel: PenguinLifeWasherCardViewModel
    @ObservedObject var deviceControlViewModel: PenguinLifeDeviceControlCardViewModel
    @ObservedObject var showerCardViewModel: ShowerStatusCardViewModel
    let isActive: Bool
    let onNavigateToSettings: () -> Void
    let onNavigateToScan: () -> Void
    let onOpenWasher: (String, String) -> Void

    private let logger = FlashLogger(name: "HomeScreen")
    @State private var restoredHandlerId: UUID?
    @State private var wasBackground = false

    var body: some View {
        VStack(spacing: 0) {
            FlashTopBar(title: "Flash") {
                Button(action: onNavigateToSettings) {
                    Image(systemName: "ellipsis")
                        .rotationEffect(.degrees(90))
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(FlashColors.onSurface)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("设置")
            }
            ScrollView {
                VStack(spacing: FlashTokens.spacingMedium) {
                    PenguinLifeBalanceCardView(viewModel: balanceCardViewModel)
                    PenguinLifeWaterCardView(viewModel: waterCardViewModel)
                    PenguinLifeWasherCardView(
                        uiState: cardViewModel.cardState,
                        onOpenDevice: onOpenWasher,
                        onMessage: { cardViewModel.showMessage($0) }
                    )
                    PenguinLifeDeviceControlCardView(
                        viewModel: deviceControlViewModel,
                        onNavigateToScan: onNavigateToScan
                    )
                    ShowerStatusCardView(viewModel: showerCardViewModel)
                }
                .padding(FlashTokens.spacingLarge)
            }
            .refreshable {
                await refreshAllAwait(trigger: "pull-to-refresh")
            }
        }
        .background(FlashColors.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .onChange(of: isActive, initial: true) { _, active in
            if active {
                registerNetworkRestore()
                refreshAll(trigger: "home-visible")
            } else {
                removeNetworkRestore()
            }
        }
        .onChange(of: waterCardViewModel.uiState.isLoggedIn) { _, loggedIn in
            if loggedIn, isActive {
                refreshAll(trigger: "login")
            }
        }
        .onDisappear { removeNetworkRestore() }
        .onChange(of: scenePhase) { _, phase in
            guard isActive else { return }
            if phase == .background {
                wasBackground = true
            } else if phase == .active && wasBackground {
                wasBackground = false
                refreshAll(trigger: "foreground")
            }
        }
    }

    private func refreshAll(trigger: String) {
        logRefresh(trigger)
        balanceCardViewModel.refreshOnEntry(reason: trigger)
        waterCardViewModel.refreshOnEntry(reason: trigger)
        cardViewModel.refreshOnEntry(reason: trigger)
        showerCardViewModel.refresh()
    }

    private func refreshAllAwait(trigger: String) async {
        logRefresh(trigger)
        async let balance: Void = balanceCardViewModel.refreshAwait(reason: trigger)
        async let water: Void = waterCardViewModel.refreshAwait(reason: trigger)
        async let washer: Void = cardViewModel.refreshAwait(reason: trigger)
        async let shower: Void = showerCardViewModel.refreshAwait()
        _ = await (balance, water, washer, shower)
    }

    private func logRefresh(_ trigger: String) {
        OperationTrace.event(
            logger: logger,
            action: "home-refresh",
            category: "process",
            outcome: nil,
            message: "home refresh requested by \(trigger)"
        )
    }

    private func registerNetworkRestore() {
        guard restoredHandlerId == nil else { return }
        let logger = self.logger
        restoredHandlerId = NetworkWatcher.shared.addRestoredHandler {
            [weak balanceCardViewModel, weak waterCardViewModel, weak cardViewModel, weak showerCardViewModel] in
            Task { @MainActor in
                OperationTrace.event(
                    logger: logger,
                    action: "home-refresh",
                    category: "process",
                    outcome: nil,
                    message: "home refresh requested by network-restored"
                )
                balanceCardViewModel?.refreshOnEntry(reason: "network-restored")
                waterCardViewModel?.refreshOnEntry(reason: "network-restored")
                cardViewModel?.refreshOnEntry(reason: "network-restored")
                showerCardViewModel?.refresh()
            }
        }
    }

    private func removeNetworkRestore() {
        guard let id = restoredHandlerId else { return }
        NetworkWatcher.shared.removeRestoredHandler(id)
        restoredHandlerId = nil
    }
}

/// 首页洗衣机卡：每个设备一列指标，仅存在倒计时的列按秒刷新。
struct PenguinLifeWasherCardView: View {
    let uiState: PenguinLifeWasherCardUiState
    let onOpenDevice: (String, String) -> Void
    let onMessage: (String) -> Void

    var body: some View {
        FlashElevatedCard {
            HStack(alignment: .top, spacing: 0) {
                ForEach(uiState.devices, id: \.goodsId) { device in
                    PenguinLifeWasherMetricColumnView(
                        device: device,
                        entry: uiState.entries[device.goodsId] ?? nil,
                        runningOrder: uiState.runningOrders[device.goodsId],
                        isLoggedIn: uiState.isLoggedIn,
                        isLoading: uiState.isLoading,
                        onOpenDevice: onOpenDevice,
                        onMessage: onMessage
                    )
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(FlashTokens.spacingLarge)
        }
    }
}

/// 单个洗衣机指标列：仅运行中且含完成时间的订单挂载秒级时间轴并读取当前时间。
private struct PenguinLifeWasherMetricColumnView: View {
    let device: PenguinLifeWasherPreset
    let entry: PenguinLifeWasherStatusEntry?
    let runningOrder: PenguinLifeWasherRunningOrder?
    let isLoggedIn: Bool
    let isLoading: Bool
    let onOpenDevice: (String, String) -> Void
    let onMessage: (String) -> Void

    var body: some View {
        if runningOrder?.completeTimeEpochMs != nil {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                column(nowEpochMs: Int64(context.date.timeIntervalSince1970 * 1000))
            }
        } else {
            column(nowEpochMs: 0)
        }
    }

    private func column(nowEpochMs: Int64) -> some View {
        let state = penguinLifeWasherCardState(
            entry: entry,
            runningOrder: runningOrder,
            isLoggedIn: isLoggedIn,
            nowEpochMs: nowEpochMs
        )
        return FlashMetricColumn(
            label: device.name,
            value: state.valueText,
            isLoading: isLoading,
            onClick: clickAction(for: state)
        )
    }

    private func clickAction(for state: PenguinLifeWasherCardState) -> (() -> Void)? {
        if isLoading {
            return nil
        }
        switch state.action {
        case .openDevice:
            return { onOpenDevice(device.goodsId, device.name) }
        case .message(let message):
            return { onMessage(message) }
        case .none:
            return nil
        }
    }
}