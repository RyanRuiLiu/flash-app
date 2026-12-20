import SwiftUI

/// 应用统一卡片：原生连续圆角容器。
struct FlashElevatedCard<Content: View>: View {
    var borderColor: Color = .clear
    @ViewBuilder let content: () -> Content

    var body: some View {
        content()
            .frame(maxWidth: .infinity)
            .background(
                FlashColors.cardBackground,
                in: RoundedRectangle(cornerRadius: FlashTokens.cardCornerRadius, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: FlashTokens.cardCornerRadius, style: .continuous)
                    .strokeBorder(borderColor, lineWidth: FlashTokens.holdBorderWidth)
            )
            .shadow(color: Color.black.opacity(0.05), radius: 6, x: 0, y: 2)
    }
}

/// 加载与就绪共用槽位的指标列：加载态使用系统占位遮罩。
struct FlashMetricColumn: View {
    @ScaledMetric(relativeTo: .headline) private var valueSlotHeight: CGFloat = 24
    let label: String?
    let value: String?
    let isLoading: Bool
    var valueFont: Font = FlashTypography.titleMedium
    var valueColor: Color = FlashColors.label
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
                    .foregroundStyle(FlashColors.secondaryLabel)
                    .lineLimit(1)
                    .multilineTextAlignment(.center)
            }
            Text(value ?? "—")
                .font(valueFont)
                .foregroundStyle(valueColor)
                .monospacedDigit()
                .lineLimit(1)
                .multilineTextAlignment(.center)
                .redacted(reason: isLoading ? .placeholder : [])
                .frame(maxWidth: .infinity)
                .frame(height: valueSlotHeight)
                .padding(.top, label != nil ? FlashTokens.spacingTiny : 0)
        }
        .padding(.horizontal, FlashTokens.metricColumnHorizontalPadding)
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
                    .foregroundStyle(.primary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 12)
                    .background(.regularMaterial, in: Capsule())
                    .overlay {
                        Capsule()
                            .strokeBorder(Color.primary.opacity(0.08), lineWidth: 0.5)
                    }
                    .shadow(color: Color.black.opacity(0.12), radius: 12, x: 0, y: 4)
                    .padding(.horizontal, FlashTokens.spacingLarge)
                    .padding(.bottom, 24)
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