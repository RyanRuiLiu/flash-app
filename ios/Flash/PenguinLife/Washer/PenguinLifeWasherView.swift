import SwiftUI

/// 洗衣机选程序页：原生分组列表展示设备、洗衣类型与附加商品，底部安全区主按钮。
struct PenguinLifeWasherView: View {
    let goodsId: String
    let deviceName: String
    private let logger = FlashLogger(name: "PenguinLifeWasherScreen")
    @StateObject private var viewModel: PenguinLifeWasherViewModel

    init(
        goodsId: String,
        deviceName: String,
        viewModel: @autoclosure @escaping () -> PenguinLifeWasherViewModel
    ) {
        self.goodsId = goodsId
        self.deviceName = deviceName
        _viewModel = StateObject(wrappedValue: viewModel())
    }

    var body: some View {
        let uiState = viewModel.uiState
        // 协调器状态跨导航存留：残留另一台设备的状态按未加载处理（空 goodsId 是失败态，不按 stale）。
        let stale = !uiState.goodsId.isEmpty && uiState.goodsId != goodsId
        let primaryAction = penguinLifeWasherPrimaryAction(uiState: uiState)
        screenContent(uiState: uiState, stale: stale)
            .navigationTitle("洗衣机")
            .navigationBarTitleDisplayMode(.inline)
            .safeAreaInset(edge: .bottom, spacing: 0) {
                if !stale, let label = primaryAction.label {
                    primaryButtonBar(
                        label: label,
                        enabled: primaryAction.enabled,
                        loading: primaryAction.loading
                    ) {
                        if let action = primaryAction.action {
                            viewModel.onAction(action)
                        }
                    }
                }
            }
            .onAppear { viewModel.start(goodsId: goodsId, deviceName: deviceName) }
            .onDisappear { viewModel.onDisappear() }
    }

    @ViewBuilder
    private func screenContent(uiState: PenguinLifeWasherUiState, stale: Bool) -> some View {
        if stale || uiState.phase == .loading {
            ProgressView("加载中")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if uiState.device == nil {
            let message = uiState.errorMessage ?? "设备信息加载失败"
            ContentUnavailableView {
                Label(message, systemImage: "exclamationmark.triangle")
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
                .task(id: message) {
                    OperationTrace.event(
                        logger: logger,
                        action: "user-message",
                        category: "process",
                        outcome: nil,
                        message: message
                    )
                }
        } else {
            washerList(uiState: uiState)
        }
    }

    private func washerList(uiState: PenguinLifeWasherUiState) -> some View {
        // 忙碌相位（取价/建单/支付）整页禁点：行内可点元素全部失效，按钮已是禁用态。
        let interactive = uiState.busyLabel == nil
        let skus = uiState.skus
        let attachGroups = orderedAttachGroups(uiState.attachItems)
        let selectedSku = skus.first { $0.skuId == uiState.selectedSkuId }
        return List {
            Section("设备") {
                deviceRow(uiState: uiState)
            }
            if !skus.isEmpty {
                Section("洗衣类型") {
                    ForEach(skus, id: \.skuId) { sku in
                        skuRow(sku: sku, selected: uiState.selectedSkuId == sku.skuId, enabled: interactive)
                    }
                }
            }
            if let attach = selectedSku?.attach, attach != 0, !attachGroups.isEmpty {
                Section("附加商品") {
                    ForEach(attachGroups, id: \.key) { group in
                        attachRow(
                            items: group.items,
                            selectedSkuIds: uiState.selectedAttachSkuIds,
                            enabled: interactive
                        )
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
    }

    private func deviceRow(uiState: PenguinLifeWasherUiState) -> some View {
        let statusLabel = penguinLifeDeviceStatusLabel(uiState.device?.deviceErrorCode)
        return VStack(alignment: .leading, spacing: 2) {
            Text(uiState.deviceName.trimmedNonBlank ?? "洗衣机")
                .font(FlashTypography.bodyLarge)
                .foregroundStyle(FlashColors.label)
            Text(statusLabel)
                .font(FlashTypography.bodyMedium)
                .foregroundStyle(deviceStatusColor(statusLabel))
            if !uiState.announcement.isEmpty {
                Text(uiState.announcement)
                    .font(FlashTypography.bodySmall)
                    .foregroundStyle(FlashColors.secondaryLabel)
            }
        }
        .padding(.vertical, 2)
    }

    /// 设备状态色：可用/占用为中性色，故障族（超时/未绑定/已停用/离线/故障/异常）用警示色。
    private func deviceStatusColor(_ statusLabel: String) -> Color {
        switch statusLabel {
        case penguinLifeLabelIdle, penguinLifeLabelInUse, penguinLifeLabelReserved:
            return FlashColors.secondaryLabel
        default:
            return FlashColors.error
        }
    }

    private func skuRow(
        sku: PenguinLifeWasherSku,
        selected: Bool,
        enabled: Bool
    ) -> some View {
        let subtitleParts: [String] = [
            sku.unit?.trimmedNonBlank.map { "约\($0)分钟" },
            sku.feature?.trimmedNonBlank,
        ].compactMap { $0 }
        let subtitle = subtitleParts.joined(separator: " · ")
        let contentColor = sku.scanAvailable ? FlashColors.label : FlashColors.secondaryLabel
        let priceText =
            sku.discountPrice?.trimmedNonBlank ?? sku.price?.trimmedNonBlank
        return Button {
            viewModel.onAction(.selectSku(skuId: sku.skuId))
        } label: {
            HStack(spacing: FlashTokens.spacingXSmall) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(sku.name ?? "")
                        .font(FlashTypography.bodyLarge)
                        .foregroundStyle(contentColor)
                    if !subtitle.isEmpty {
                        Text(subtitle)
                            .font(FlashTypography.bodySmall)
                            .foregroundStyle(FlashColors.secondaryLabel)
                    }
                }
                Spacer(minLength: FlashTokens.spacingXSmall)
                Text(priceText.map { "¥\($0)" } ?? "¥")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(contentColor)
                    .monospacedDigit()
                Image(systemName: "checkmark")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(FlashColors.accent)
                    .opacity(selected ? 1 : 0)
                    .accessibilityHidden(true)
            }
            .padding(.vertical, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!(enabled && sku.scanAvailable))
        .opacity(enabled ? 1 : 0.38)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    /// 附加商品行：与洗衣类型行同结构，行尾选择控件为勾选方框。
    private func attachRow(
        items: [PenguinLifeWasherAttachItem],
        selectedSkuIds: Set<String>,
        enabled: Bool
    ) -> some View {
        let selected = items.first { selectedSkuIds.contains($0.skuId) }
        let onePortion = items.first { $0.copies == 1 } ?? items.min { $0.copies < $1.copies } ?? items[0]
        let display = selected ?? onePortion
        let title = items.first?.categoryName?.trimmedNonBlank ?? "附加商品"
        let checked = selected != nil
        let targetSkuId = selected?.skuId ?? onePortion.skuId
        return Button {
            viewModel.onAction(.toggleAttach(attachSkuId: targetSkuId))
        } label: {
            HStack(spacing: FlashTokens.spacingXSmall) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(FlashTypography.bodyLarge)
                        .foregroundStyle(FlashColors.label)
                    if let description = display.description?.trimmedNonBlank {
                        Text(description)
                            .font(FlashTypography.bodySmall)
                            .foregroundStyle(FlashColors.secondaryLabel)
                    }
                }
                Spacer(minLength: FlashTokens.spacingXSmall)
                Text("¥\(display.price ?? "") / 份")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.label)
                    .monospacedDigit()
                Image(systemName: checked ? "checkmark.square.fill" : "square")
                    .font(.body)
                    .foregroundStyle(checked ? FlashColors.accent : FlashColors.tertiaryLabel)
            }
            .padding(.vertical, 2)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.38)
        .accessibilityAddTraits(checked ? .isSelected : [])
    }

    private func primaryButtonBar(
        label: String,
        enabled: Bool,
        loading: Bool,
        onClick: @escaping () -> Void
    ) -> some View {
        Button(action: onClick) {
            HStack(spacing: FlashTokens.spacingXSmall) {
                if loading {
                    ProgressView()
                        .controlSize(.small)
                        .tint(FlashColors.onAccent)
                }
                Text(label)
                    .font(FlashTypography.labelLarge)
            }
            .foregroundStyle(FlashColors.onAccent)
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        .buttonBorderShape(.capsule)
        .tint(FlashColors.accent)
        .disabled(!enabled)
        .padding(.horizontal, FlashTokens.spacingLarge)
        .padding(.vertical, FlashTokens.spacingMedium)
        .background(.bar)
    }

    /// 附加商品按分类分组，保持服务端返回顺序。
    private func orderedAttachGroups(
        _ items: [PenguinLifeWasherAttachItem]
    ) -> [(key: String, items: [PenguinLifeWasherAttachItem])] {
        var order: [String] = []
        var map: [String: [PenguinLifeWasherAttachItem]] = [:]
        for item in items {
            let key = item.categoryCode ?? item.categoryName ?? "附加商品"
            if map[key] == nil {
                order.append(key)
                map[key] = []
            }
            map[key]?.append(item)
        }
        return order.map { ($0, map[$0] ?? []) }
    }
}