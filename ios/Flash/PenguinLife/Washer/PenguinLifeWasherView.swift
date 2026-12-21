import SwiftUI

/// 洗衣机选程序页：设备、洗衣类型、附加商品分区与底部主按钮。
struct PenguinLifeWasherView: View {
    let goodsId: String
    let deviceName: String
    let onNavigateBack: () -> Void
    private let logger = FlashLogger(name: "PenguinLifeWasherScreen")
    @StateObject private var viewModel: PenguinLifeWasherViewModel

    init(
        goodsId: String,
        deviceName: String,
        onNavigateBack: @escaping () -> Void,
        viewModel: @autoclosure @escaping () -> PenguinLifeWasherViewModel
    ) {
        self.goodsId = goodsId
        self.deviceName = deviceName
        self.onNavigateBack = onNavigateBack
        _viewModel = StateObject(wrappedValue: viewModel())
    }

    var body: some View {
        let uiState = viewModel.uiState
        // 协调器状态跨导航存留：残留另一台设备的状态按未加载处理（空 goodsId 是失败态，不按 stale）。
        let stale = !uiState.goodsId.isEmpty && uiState.goodsId != goodsId
        let primaryAction = penguinLifeWasherPrimaryAction(uiState: uiState)
        VStack(spacing: 0) {
            FlashTopBar(title: "洗衣机", onBack: onNavigateBack)
            ScrollView {
                screenContent(uiState: uiState, stale: stale)
            }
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
        .background(FlashColors.background.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .onAppear { viewModel.start(goodsId: goodsId, deviceName: deviceName) }
        .onDisappear { viewModel.onDisappear() }
    }

    @ViewBuilder
    private func screenContent(uiState: PenguinLifeWasherUiState, stale: Bool) -> some View {
        if stale || uiState.phase == .loading {
            HStack {
                Spacer()
                ProgressView()
                Spacer()
            }
            .padding(.vertical, FlashTokens.spacingLarge)
        } else if uiState.device == nil {
            let message = uiState.errorMessage ?? "设备信息加载失败"
            Text(message)
                .font(FlashTypography.bodyMedium)
                .foregroundStyle(FlashColors.error)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, FlashTokens.spacingLarge)
                .padding(.vertical, FlashTokens.spacingMedium)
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
            formContent(uiState: uiState)
        }
    }

    private func formContent(uiState: PenguinLifeWasherUiState) -> some View {
        // 忙碌相位（取价/建单/支付）整页禁点：行内可点元素全部失效，按钮已是禁用态。
        let interactive = uiState.busyLabel == nil
        let skus = uiState.skus
        let attachGroups = orderedAttachGroups(uiState.attachItems)
        let selectedSku = skus.first { $0.skuId == uiState.selectedSkuId }
        return VStack(spacing: 0) {
            deviceSection(uiState: uiState)
            Divider().overlay(FlashColors.outlineVariant)
            if !skus.isEmpty {
                skuSection(skus: skus, selectedSkuId: uiState.selectedSkuId, enabled: interactive)
                Divider().overlay(FlashColors.outlineVariant)
            }
            if let attach = selectedSku?.attach, attach != 0, !attachGroups.isEmpty {
                attachSection(
                    groups: attachGroups,
                    selectedSkuIds: uiState.selectedAttachSkuIds,
                    enabled: interactive
                )
            }
        }
    }

    private func deviceSection(uiState: PenguinLifeWasherUiState) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("设备")
            VStack(alignment: .leading, spacing: 2) {
                Text(uiState.deviceName.trimmedNonBlank ?? "洗衣机")
                    .font(FlashTypography.bodyLarge)
                    .foregroundStyle(FlashColors.onSurface)
                let statusLabel = penguinLifeDeviceStatusLabel(uiState.device?.deviceErrorCode)
                Text(statusLabel)
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(deviceStatusColor(statusLabel))
                if !uiState.announcement.isEmpty {
                    Text(uiState.announcement)
                        .font(FlashTypography.bodySmall)
                        .foregroundStyle(FlashColors.onSurfaceVariant)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, FlashTokens.spacingLarge)
            .padding(.vertical, FlashTokens.spacingMedium)
        }
    }

    /// 设备状态色：可用/占用为中性色，故障族（超时/未绑定/已停用/离线/故障/异常）用警示色。
    private func deviceStatusColor(_ statusLabel: String) -> Color {
        switch statusLabel {
        case penguinLifeLabelIdle, penguinLifeLabelInUse, penguinLifeLabelReserved:
            return FlashColors.onSurfaceVariant
        default:
            return FlashColors.error
        }
    }

    private func sectionTitle(_ title: String) -> some View {
        Text(title)
            .font(FlashTypography.titleSmall)
            .foregroundStyle(FlashColors.primary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, FlashTokens.spacingLarge)
            .padding(.vertical, FlashTokens.spacingXSmall)
    }

    private func skuSection(
        skus: [PenguinLifeWasherSku],
        selectedSkuId: String?,
        enabled: Bool
    ) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("洗衣类型")
            ForEach(skus, id: \.skuId) { sku in
                skuRow(sku: sku, selected: selectedSkuId == sku.skuId, enabled: enabled)
            }
        }
    }

    /// 洗衣程序行：名称/副标题 + 行尾价格 + 行尾单选框；不可选整行置灰。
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
        let contentColor = sku.scanAvailable ? FlashColors.onSurface : FlashColors.onSurfaceVariant
        let priceText =
            sku.discountPrice?.trimmedNonBlank ?? sku.price?.trimmedNonBlank
        return Button {
            viewModel.onAction(.selectSku(skuId: sku.skuId))
        } label: {
            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(sku.name ?? "")
                        .font(FlashTypography.bodyLarge)
                        .foregroundStyle(contentColor)
                    if !subtitle.isEmpty {
                        Text(subtitle)
                            .font(FlashTypography.bodySmall)
                            .foregroundStyle(FlashColors.onSurfaceVariant)
                    }
                }
                Spacer(minLength: FlashTokens.spacingXSmall)
                Text(priceText.map { "¥\($0)" } ?? "¥")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(contentColor)
                    .padding(.trailing, FlashTokens.spacingXSmall)
                Image(systemName: selected ? "largecircle.fill.circle" : "circle")
                    .font(.system(size: 20))
                    .foregroundStyle(selected ? FlashColors.primary : FlashColors.outline)
            }
            .padding(.horizontal, FlashTokens.spacingLarge)
            .frame(minHeight: FlashTokens.listRowMinHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!(enabled && sku.scanAvailable))
        .opacity(enabled ? 1 : 0.38)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func attachSection(
        groups: [(key: String, items: [PenguinLifeWasherAttachItem])],
        selectedSkuIds: Set<String>,
        enabled: Bool
    ) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            sectionTitle("附加商品")
            ForEach(groups, id: \.key) { group in
                attachRow(items: group.items, selectedSkuIds: selectedSkuIds, enabled: enabled)
            }
        }
    }

    /// 附加商品行：与洗衣类型行同结构，行尾选择控件换成复选框。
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
            HStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(FlashTypography.bodyLarge)
                        .foregroundStyle(FlashColors.onSurface)
                    if let description = display.description?.trimmedNonBlank {
                        Text(description)
                            .font(FlashTypography.bodySmall)
                            .foregroundStyle(FlashColors.onSurfaceVariant)
                    }
                }
                Spacer(minLength: FlashTokens.spacingXSmall)
                Text("¥\(display.price ?? "") / 份")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.onSurface)
                    .padding(.trailing, FlashTokens.spacingXSmall)
                Image(systemName: checked ? "checkmark.square.fill" : "square")
                    .font(.system(size: 20))
                    .foregroundStyle(checked ? FlashColors.primary : FlashColors.outline)
            }
            .padding(.horizontal, FlashTokens.spacingLarge)
            .frame(minHeight: FlashTokens.listRowMinHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.38)
    }

    private func primaryButtonBar(
        label: String,
        enabled: Bool,
        loading: Bool,
        onClick: @escaping () -> Void
    ) -> some View {
        VStack(spacing: 0) {
            Button(action: onClick) {
                HStack(spacing: FlashTokens.spacingTiny) {
                    Text(label)
                        .font(FlashTypography.labelLarge)
                    // 转圈槽位恒定占位：loading 增减不改变文字位置。
                    ZStack {
                        if loading {
                            ProgressView()
                                .progressViewStyle(.circular)
                                .tint(FlashColors.onPrimary)
                                .scaleEffect(0.7)
                        }
                    }
                    .frame(width: FlashTokens.buttonProgressSize, height: FlashTokens.buttonProgressSize)
                }
                .foregroundStyle(enabled ? FlashColors.onPrimary : FlashColors.onSurface.opacity(0.38))
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(
                    enabled ? FlashColors.primary : FlashColors.onSurface.opacity(0.12),
                    in: Capsule()
                )
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!enabled)
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .padding(.vertical, FlashTokens.spacingMedium)
        .background(FlashColors.background)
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