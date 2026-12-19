import SwiftUI

/// 首页：洗衣机状态卡 + 扫码入口卡。
/// 首阶段不含余额、水机、浴室卡片；水机控制格属后续阶段。
struct HomeView: View {
    @Environment(\.scenePhase) private var scenePhase
    @ObservedObject var cardViewModel: PenguinLifeWasherCardViewModel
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
                    PenguinLifeWasherCardView(
                        uiState: cardViewModel.cardState,
                        onOpenDevice: onOpenWasher,
                        onMessage: { cardViewModel.showMessage($0) }
                    )
                    PenguinLifeScanEntryCard(onNavigateToScan: onNavigateToScan)
                }
                .padding(FlashTokens.spacingLarge)
            }
            .refreshable {
                await cardViewModel.refreshAwait(reason: "pull-to-refresh")
            }
        }
        .background(FlashColors.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .onAppear {
            registerNetworkRestore()
            refreshAll(trigger: "foreground")
        }
        .onDisappear {
            if let id = restoredHandlerId {
                NetworkWatcher.shared.removeRestoredHandler(id)
                restoredHandlerId = nil
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background {
                wasBackground = true
            } else if phase == .active && wasBackground {
                wasBackground = false
                refreshAll(trigger: "foreground")
            }
        }
    }

    private func refreshAll(trigger: String) {
        OperationTrace.event(
            logger: logger,
            action: "home-refresh",
            category: "process",
            outcome: nil,
            message: "home refresh requested by \(trigger)"
        )
        cardViewModel.refreshOnEntry(reason: trigger)
    }

    private func registerNetworkRestore() {
        guard restoredHandlerId == nil else { return }
        let logger = self.logger
        restoredHandlerId = NetworkWatcher.shared.addRestoredHandler { [weak cardViewModel] in
            guard let cardViewModel else { return }
            Task { @MainActor in
                OperationTrace.event(
                    logger: logger,
                    action: "home-refresh",
                    category: "process",
                    outcome: nil,
                    message: "home refresh requested by network-restored"
                )
                cardViewModel.refreshOnEntry(reason: "network-restored")
            }
        }
    }
}

/// 首页洗衣机卡：每个设备一列指标，每秒刷新剩余时间。
struct PenguinLifeWasherCardView: View {
    let uiState: PenguinLifeWasherCardUiState
    let onOpenDevice: (String, String) -> Void
    let onMessage: (String) -> Void

    var body: some View {
        FlashElevatedCard {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let nowEpochMs = Int64(context.date.timeIntervalSince1970 * 1000)
                HStack(alignment: .top, spacing: 0) {
                    ForEach(uiState.devices, id: \.goodsId) { device in
                        let state = penguinLifeWasherCardState(
                            entry: uiState.entries[device.goodsId] ?? nil,
                            runningOrder: uiState.runningOrders[device.goodsId],
                            isLoggedIn: uiState.isLoggedIn,
                            nowEpochMs: nowEpochMs
                        )
                        FlashMetricColumn(
                            label: device.name,
                            value: state.valueText,
                            isLoading: uiState.isLoading,
                            onClick: clickAction(for: state, device: device)
                        )
                        .frame(maxWidth: .infinity)
                    }
                }
                .padding(FlashTokens.spacingLarge)
            }
        }
    }

    private func clickAction(
        for state: PenguinLifeWasherCardState,
        device: PenguinLifeWasherPreset
    ) -> (() -> Void)? {
        if uiState.isLoading {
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

/// 设备控制卡的扫一扫入口格；水机设备格属后续阶段。
struct PenguinLifeScanEntryCard: View {
    let onNavigateToScan: () -> Void

    private let columns = Array(
        repeating: GridItem(.flexible(), spacing: FlashTokens.quickGridSpacing),
        count: 4
    )

    var body: some View {
        FlashElevatedCard {
            LazyVGrid(columns: columns, spacing: FlashTokens.quickGridSpacing) {
                Button(action: onNavigateToScan) {
                    VStack(spacing: 0) {
                        Image(systemName: "qrcode.viewfinder")
                            .font(.system(size: FlashTokens.quickCellIconSize))
                            .foregroundStyle(FlashColors.onSurfaceVariant)
                            .frame(height: 24)
                        Text("扫一扫")
                            .font(FlashTypography.labelSmall)
                            .foregroundStyle(FlashColors.onSurface)
                            .padding(.top, FlashTokens.spacingTiny)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, FlashTokens.spacingXSmall)
                    .background(
                        FlashColors.quickCellContainer,
                        in: RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous)
                    )
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("扫一扫")
            }
            .padding(FlashTokens.spacingLarge)
        }
    }
}