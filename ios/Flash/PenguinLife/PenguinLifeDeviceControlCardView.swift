import SwiftUI

/// 设备控制卡：扫一扫格 + 个人设备格，点击开停出水。
struct PenguinLifeDeviceControlCardView: View {
    @ObservedObject var viewModel: PenguinLifeDeviceControlCardViewModel
    let onNavigateToScan: () -> Void

    var body: some View {
        FlashElevatedCard {
            HStack(alignment: .top, spacing: FlashTokens.quickGridSpacing) {
                firstCell
                ForEach(viewModel.devices, id: \.goodsId) { device in
                    deviceCell(
                        device: device,
                        phase: viewModel.phases[device.goodsId] ?? .idle
                    )
                }
            }
            .padding(FlashTokens.spacingLarge)
        }
    }

    @ViewBuilder
    private var firstCell: some View {
        // 第一格：扫一扫入口；扫码放行的设备出水中时切为该设备相位，结算后自动恢复。
        if let scanned = viewModel.scannedDevice, (viewModel.phases[scanned.goodsId] ?? .idle) != .idle {
            deviceCell(device: scanned, phase: viewModel.phases[scanned.goodsId] ?? .idle)
        } else {
            scanCell
        }
    }

    private var scanCell: some View {
        FlashQuickCell(contentDescription: Self.scanLabel, enabled: true, action: onNavigateToScan) {
            VStack(spacing: 0) {
                Image(systemName: "qrcode.viewfinder")
                    .font(.system(size: FlashTokens.quickCellIconSize))
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .frame(height: Self.iconSlotHeight)
                Text(Self.scanLabel)
                    .font(FlashTypography.labelSmall)
                    .foregroundStyle(FlashColors.onSurface)
                    .padding(.top, FlashTokens.spacingTiny)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func deviceCell(device: PenguinLifeDevice, phase: PenguinLifeDevicePhase) -> some View {
        let clickable = phase == .idle || phase == .running
        return FlashQuickCell(
            contentDescription: cellA11yText(device: device, phase: phase),
            enabled: clickable,
            showShimmer: phase == .running,
            action: { viewModel.onDeviceTap(device) }
        ) {
            VStack(spacing: 0) {
                cellIcon(phase: phase)
                    .frame(height: Self.iconSlotHeight)
                Text(cellLabel(device: device, phase: phase))
                    .font(FlashTypography.labelSmall)
                    .foregroundStyle(FlashColors.onSurface)
                    .lineLimit(1)
                    .padding(.top, FlashTokens.spacingTiny)
            }
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private func cellIcon(phase: PenguinLifeDevicePhase) -> some View {
        switch phase {
        case .starting:
            ProgressView()
                .tint(FlashColors.primary)
                .frame(width: FlashTokens.quickCellIconSize, height: FlashTokens.quickCellIconSize)
        case .stopping:
            ProgressView()
                .tint(FlashColors.onSurfaceVariant)
                .frame(width: FlashTokens.quickCellIconSize, height: FlashTokens.quickCellIconSize)
        case .running:
            Image(systemName: "drop.fill")
                .font(.system(size: FlashTokens.quickCellIconSize))
                .foregroundStyle(FlashColors.primary)
        case .idle:
            Image(systemName: "drop")
                .font(.system(size: FlashTokens.quickCellIconSize))
                .foregroundStyle(FlashColors.onSurfaceVariant)
        }
    }

    private func cellLabel(device: PenguinLifeDevice, phase: PenguinLifeDevicePhase) -> String {
        switch phase {
        case .idle: return device.name
        case .starting: return Self.startingLabel
        case .running: return Self.runningLabel
        case .stopping: return Self.stoppingLabel
        }
    }

    private func cellA11yText(device: PenguinLifeDevice, phase: PenguinLifeDevicePhase) -> String {
        switch phase {
        case .idle: return device.name
        default: return "\(device.name)，\(cellLabel(device: device, phase: phase))"
        }
    }

    private static let scanLabel = "扫一扫"
    private static let startingLabel = "解锁中"
    private static let runningLabel = "点击结算"
    private static let stoppingLabel = "结算中"
    private static let iconSlotHeight: CGFloat = 24
}