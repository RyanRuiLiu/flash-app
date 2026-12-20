import Foundation
import SwiftUI

/// 浴室状态主页卡（纯展示 + 圆环点击；刷新由协调器编排）。
struct ShowerStatusCardView: View {
    @ObservedObject var viewModel: ShowerStatusCardViewModel

    private static let logger = FlashLogger(name: "ShowerStatusCard")
    @ScaledMetric(relativeTo: .headline) private var slotHeight: CGFloat = 40
    @State private var holdFeedbackTrigger = 0

    init(viewModel: ShowerStatusCardViewModel) {
        self.viewModel = viewModel
    }

    var body: some View {
        let uiState = viewModel.uiState
        FlashElevatedCard(borderColor: Self.holdBorderColor(uiState.holdState)) {
            ZStack {
                Color.clear
                    .contentShape(Rectangle())
                    .onLongPressGesture(minimumDuration: 0.5) {
                        holdFeedbackTrigger += 1
                        viewModel.toggleHold()
                    }
                contentSlot(uiState)
                    .padding(FlashTokens.spacingLarge)
                    .frame(maxWidth: .infinity)
                    .allowsHitTesting(uiState.phase == .grid)
            }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: holdFeedbackTrigger)
        .animation(.easeInOut(duration: 0.25), value: uiState.holdState)
    }

    private static func holdBorderColor(_ state: ShowerHoldState) -> Color {
        switch state {
        case .none:
            return Color.clear
        case .pending:
            return ShowerDoorStateColors.tertiary
        case .arming, .applied:
            return FlashColors.error
        }
    }

    @ViewBuilder
    private func contentSlot(_ uiState: ShowerStatusCardUiState) -> some View {
        Group {
            switch uiState.phase {
            case .loading:
                ProgressView("加载中")
                    .font(FlashTypography.bodyMedium)
                    .frame(maxWidth: .infinity)
                    .frame(height: slotHeight)
                    .accessibilityLabel("加载中")
            case .message(let text):
                Text(text)
                    .font(FlashTypography.titleMedium)
                    .foregroundStyle(FlashColors.label)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .frame(height: slotHeight)
                    .id(text)
                    .onAppear {
                        OperationTrace.event(
                            logger: Self.logger,
                            action: "user-message",
                            category: "process",
                            outcome: nil,
                            message: text
                        )
                    }
            case .grid:
                ShowerDoorGridView(
                    uiState: uiState,
                    onDoorClick: { door in viewModel.commandCoordinator.onDoorClick(door) },
                    onDoorLongClick: { door in viewModel.commandCoordinator.onDoorLongClick(door) }
                )
                .frame(height: slotHeight)
            }
        }
        .animation(.easeInOut(duration: 0.25), value: uiState.phase)
    }
}

private struct ShowerDoorGridView: View {
    let uiState: ShowerStatusCardUiState
    let onDoorClick: (ShowerDoor) -> Void
    let onDoorLongClick: (ShowerDoor) -> Void

    var body: some View {
        HStack(spacing: FlashTokens.quickGridSpacing) {
            ForEach(uiState.doors, id: \.doorNo) { door in
                ShowerDoorCellView(
                    door: door,
                    uiState: uiState,
                    onClick: { onDoorClick(door) },
                    onLongClick: { onDoorLongClick(door) }
                )
            }
        }
        .frame(maxWidth: .infinity)
    }
}

private struct ShowerDoorCellView: View {
    let door: ShowerDoor
    let uiState: ShowerStatusCardUiState
    let onClick: () -> Void
    let onLongClick: () -> Void

    private var hasActiveTimer: Bool {
        ShowerDoorClickActions.showAssignedDuration(state: door.state) && door.openTime > 0
    }

    var body: some View {
        if hasActiveTimer {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                cell(serverNowSeconds: serverNowSeconds(at: context.date))
            }
        } else {
            cell(serverNowSeconds: serverNowSeconds(at: Date()))
        }
    }

    private func serverNowSeconds(at date: Date) -> Int64 {
        Int64(floor(date.timeIntervalSince1970 - uiState.clockSkewSeconds))
    }

    private func cell(serverNowSeconds: Int64) -> some View {
        let visual = ShowerDoorCellPresentation.resolveCell(
            door: door,
            serverNowSeconds: serverNowSeconds,
            credentialPairs: uiState.credentials.pairs,
            pendingDoorNos: uiState.pendingDoorNos,
            waterPendingDoorNos: uiState.waterPendingDoorNos,
            waterBoardStatuses: uiState.waterBoardStatuses,
            stateColor: ShowerDoorStateColors.dynamicColor(state: door.state)
        )
        return ShowerDoorProgressRing(
            doorNo: door.doorNo,
            stateColor: visual.stateColor,
            progress: visual.progress,
            isMine: visual.isMine,
            waterStroke: visual.showWaterStroke,
            showIndeterminate: visual.showIndeterminate,
            doorNumberColor: FlashColors.label,
            clickEnabled: visual.clickEnabled,
            contentDescription: visual.contentDescription,
            onClick: onClick,
            onLongClick: onLongClick
        )
        .frame(maxWidth: .infinity)
    }
}