import SwiftUI
import UIKit

/// 浴室状态设置分区：Ryan Liu 账号登录态（账号行 + 独立账号 ID 行）、账密组增删与长按拖拽排序、
/// 添加账号与保存同排等宽。
struct ShowerSettingsSectionView: View {
    @ObservedObject var viewModel: ShowerSettingsViewModel
    @Environment(\.openURL) private var openURL

    @State private var draggingIndex: Int?
    @State private var dragOffsetY: CGFloat = 0
    @State private var lastDragTranslationY: CGFloat = 0

    private static let rowHeight: CGFloat = 86

    init(viewModel: ShowerSettingsViewModel) {
        self.viewModel = viewModel
    }

    var body: some View {
        let uiState = viewModel.uiState
        VStack(alignment: .leading, spacing: 0) {
            Text("浴室状态")
                .font(FlashTypography.titleSmall)
                .foregroundStyle(FlashColors.primary)
                .padding(.horizontal, FlashTokens.spacingLarge)
                .padding(.vertical, FlashTokens.spacingXSmall)
            accountRow(uiState)
            if uiState.isLoggedIn {
                accountIdRow(uiState)
            }
            pairRows(uiState)
            actionsRow(uiState)
            Divider()
        }
        .task {
            await observeMessages()
        }
        .task {
            await observeBrowserUrls()
        }
    }

    @MainActor
    private func observeMessages() async {
        for await message in viewModel.messages.values {
            if Task.isCancelled { break }
            FlashToastCenter.shared.show(message)
        }
    }

    @MainActor
    private func observeBrowserUrls() async {
        for await urlString in viewModel.browserUrls.values {
            if Task.isCancelled { break }
            if let url = URL(string: urlString) {
                openURL(url)
            }
        }
    }

    private func accountRow(_ uiState: ShowerSettingsUiState) -> some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Ryan Liu 账号")
                    .font(FlashTypography.bodyLarge)
                    .foregroundStyle(FlashColors.onSurface)
                Text(uiState.isLoggedIn ? uiState.accountLabel : "未登录")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            Spacer(minLength: 0)
            FlashOutlinedButton(label: uiState.isLoggedIn ? "退出登录" : "登录") {
                viewModel.onAction(uiState.isLoggedIn ? .logout : .login)
            }
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .frame(minHeight: FlashTokens.listRowMinHeight)
    }

    /// 账号 ID 独立行：展示账号 UUID，单行截断，点击复制完整值并提示「已复制」。
    private func accountIdRow(_ uiState: ShowerSettingsUiState) -> some View {
        Button {
            viewModel.copyAccountId()
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text("账号 ID")
                    .font(FlashTypography.bodyLarge)
                    .foregroundStyle(FlashColors.onSurface)
                Text(uiState.accountId)
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, FlashTokens.spacingLarge)
            .frame(minHeight: FlashTokens.listRowMinHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(uiState.accountId.trimmedNonBlank == nil)
    }

    @ViewBuilder
    private func pairRows(_ uiState: ShowerSettingsUiState) -> some View {
        ForEach(uiState.pairInputs.indices, id: \.self) { index in
            pairRow(index: index, pair: uiState.pairInputs[index])
                .zIndex(draggingIndex == index ? 1 : 0)
                .offset(y: draggingIndex == index ? dragOffsetY : 0)
                .animation(.easeInOut(duration: 0.18), value: draggingIndex)
        }
    }

    private func pairRow(index: Int, pair: ShowerPairInput) -> some View {
        GeometryReader { proxy in
            let spacing = FlashTokens.spacingXSmall
            let handleWidth: CGFloat = 24
            let removeWidth: CGFloat = 32
            let available = max(proxy.size.width - handleWidth - removeWidth - spacing * 3, 0)
            let studentWidth = available / 1.8
            let passwordWidth = available * 0.8 / 1.8
            HStack(spacing: spacing) {
                Image(systemName: "line.3.horizontal")
                    .font(.system(size: 18, weight: .medium))
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .frame(width: handleWidth, height: 44)
                    .contentShape(Rectangle())
                    .accessibilityLabel("长按拖动调整顺序")
                    .gesture(rowDragGesture(index: index))
                FlashOutlinedField(
                    label: "学号",
                    text: studentIdBinding(index: index),
                    keyboardType: .default
                )
                .frame(width: studentWidth)
                FlashOutlinedField(
                    label: "密码",
                    text: passwordBinding(index: index),
                    keyboardType: .numberPad,
                    isSecure: true
                )
                .frame(width: passwordWidth)
                Button {
                    viewModel.onAction(.removePair(index: index))
                } label: {
                    Image(systemName: "trash")
                        .font(.system(size: 18, weight: .medium))
                        .foregroundStyle(FlashColors.onSurfaceVariant)
                        .frame(width: removeWidth, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("删除该账号")
            }
            .frame(height: 70)
            .padding(.vertical, FlashTokens.spacingXSmall)
            .background(
                draggingIndex == index ? FlashColors.surface : Color.clear,
                in: RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous)
            )
        }
        .frame(height: Self.rowHeight)
        .padding(.horizontal, FlashTokens.spacingLarge)
    }

    private func studentIdBinding(index: Int) -> Binding<String> {
        Binding(
            get: {
                let inputs = viewModel.uiState.pairInputs
                guard inputs.indices.contains(index) else { return "" }
                return inputs[index].studentId
            },
            set: { value in
                viewModel.onAction(.studentIdChange(index: index, value: value))
            }
        )
    }

    private func passwordBinding(index: Int) -> Binding<String> {
        Binding(
            get: {
                let inputs = viewModel.uiState.pairInputs
                guard inputs.indices.contains(index) else { return "" }
                return inputs[index].password
            },
            set: { value in
                viewModel.onAction(.passwordChange(index: index, value: value))
            }
        )
    }

    /// 长按把手进入拖拽排序：累计位移每越过一行高度即与相邻行换位，列表顺序即分配优先级。
    private func rowDragGesture(index: Int) -> some Gesture {
        DragGesture(minimumDistance: 0)
            .onChanged { value in
                if draggingIndex == nil {
                    draggingIndex = index
                    dragOffsetY = 0
                    lastDragTranslationY = 0
                    UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                }
                let delta = value.translation.height - lastDragTranslationY
                lastDragTranslationY = value.translation.height
                dragOffsetY += delta
                guard let from = draggingIndex else { return }
                let lastIndex = viewModel.uiState.pairInputs.count - 1
                guard lastIndex >= 0 else { return }
                let steps = Int((dragOffsetY / Self.rowHeight).rounded())
                if steps != 0 {
                    let target = min(max(from + steps, 0), lastIndex)
                    if target != from {
                        viewModel.onAction(.reorderPair(from: from, to: target))
                        draggingIndex = target
                        dragOffsetY -= CGFloat(steps) * Self.rowHeight
                    }
                }
            }
            .onEnded { _ in
                draggingIndex = nil
                dragOffsetY = 0
                lastDragTranslationY = 0
            }
    }

    private func actionsRow(_ uiState: ShowerSettingsUiState) -> some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            FlashOutlinedButton(label: "添加账号") {
                viewModel.onAction(.addPair)
            }
            .frame(maxWidth: .infinity)
            FlashFilledButton(
                label: uiState.isSaving ? "保存中…" : "保存",
                enabled: uiState.canSave
            ) {
                viewModel.onAction(.saveCredentials)
            }
            .frame(maxWidth: .infinity)
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .padding(.vertical, FlashTokens.spacingXSmall)
    }
}