import SwiftUI

/// 应用统一卡片：圆角容器 + 阴影；容器色恒比页面底亮一档。
struct FlashElevatedCard<Content: View>: View {
    var borderColor: Color = .clear
    @ViewBuilder let content: () -> Content

    var body: some View {
        content()
            .frame(maxWidth: .infinity)
            .background(
                FlashColors.cardContainer,
                in: RoundedRectangle(cornerRadius: FlashTokens.cardCornerRadius, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: FlashTokens.cardCornerRadius, style: .continuous)
                    .strokeBorder(borderColor, lineWidth: FlashTokens.holdBorderWidth)
            )
            .shadow(color: Color.black.opacity(0.08), radius: 3, x: 0, y: 1)
    }
}

/// 加载与就绪共用槽位的指标列：label 在上、value 在下；加载态为扫光条。
struct FlashMetricColumn: View {
    let label: String?
    let value: String?
    let isLoading: Bool
    var valueFont: Font = FlashTypography.titleMedium
    var valueColor: Color = FlashColors.onSurface
    var onClick: (() -> Void)?

    var body: some View {
        Group {
            if let onClick {
                Button(action: onClick) {
                    columnContent
                }
                .buttonStyle(.plain)
            } else {
                columnContent
            }
        }
    }

    private var columnContent: some View {
        VStack(spacing: 0) {
            if let label {
                Text(label)
                    .font(FlashTypography.labelMedium)
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .lineLimit(1)
                    .multilineTextAlignment(.center)
            }
            ZStack {
                if isLoading {
                    FlashShimmerBar()
                } else {
                    Text(value ?? "—")
                        .font(valueFont)
                        .foregroundStyle(valueColor)
                        .lineLimit(1)
                        .multilineTextAlignment(.center)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 24)
            .padding(.top, label != nil ? FlashTokens.spacingTiny : 0)
        }
        .padding(.horizontal, FlashTokens.metricColumnHorizontalPadding)
    }
}

/// 指标加载扫光条。
struct FlashShimmerBar: View {
    @State private var pulsing = false

    var body: some View {
        RoundedRectangle(cornerRadius: FlashTokens.shimmerBarCornerRadius, style: .continuous)
            .fill(FlashColors.surfaceVariant)
            .frame(width: FlashTokens.shimmerBarWidth, height: FlashTokens.shimmerBarHeight)
            .opacity(pulsing ? 0.5 : 1)
            .animation(.easeInOut(duration: 0.8).repeatForever(autoreverses: true), value: pulsing)
            .onAppear { pulsing = true }
    }
}

/// 页面顶栏：返回按钮 + 标题 + 可选尾部操作。
struct FlashTopBar<Trailing: View>: View {
    let title: String
    var onBack: (() -> Void)?
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 0) {
            if let onBack {
                Button(action: onBack) {
                    Image(systemName: "chevron.left")
                        .font(.system(size: 18, weight: .semibold))
                        .foregroundStyle(FlashColors.onSurface)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("返回")
            } else {
                Spacer().frame(width: FlashTokens.spacingLarge)
            }
            Text(title)
                .font(FlashTypography.titleLarge)
                .foregroundStyle(FlashColors.onSurface)
                .lineLimit(1)
            Spacer(minLength: 0)
            trailing()
        }
        .padding(.horizontal, 4)
        .frame(minHeight: 52)
        .background(FlashColors.background)
    }
}

extension FlashTopBar where Trailing == EmptyView {
    init(title: String, onBack: (() -> Void)? = nil) {
        self.title = title
        self.onBack = onBack
        self.trailing = { EmptyView() }
    }
}

/// 顶层 Toast 浮层：展示 `FlashToastCenter` 当前文案并记录消息日志。
struct FlashToastOverlay: View {
    @ObservedObject private var center = FlashToastCenter.shared
    private let logger = FlashLogger(name: "FlashToastEffect")

    var body: some View {
        VStack {
            Spacer()
            if let toast = center.toast {
                Text(toast.message)
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.inverseOnSurface)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, FlashTokens.spacingLarge)
                    .padding(.vertical, 10)
                    .background(FlashColors.inverseSurface, in: Capsule())
                    .padding(.horizontal, FlashTokens.spacingLarge)
                    .padding(.bottom, 48)
                    .transition(.opacity.combined(with: .move(edge: .bottom)))
                    .id(toast.id)
            }
        }
        .animation(.easeInOut(duration: 0.2), value: center.toast)
        .allowsHitTesting(false)
        .onChange(of: center.toast) { _, newValue in
            if let newValue {
                OperationTrace.event(
                    logger: logger,
                    action: "user-message",
                    category: "process",
                    outcome: nil,
                    message: newValue.message
                )
            }
        }
    }
}