import SwiftUI

/// 设备格：容器 + 内容 + 出水中扫光底。
struct FlashQuickCell<Content: View>: View {
    let contentDescription: String?
    let enabled: Bool
    var showShimmer: Bool = false
    let action: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        Button(action: action) {
            content()
                .frame(maxWidth: .infinity)
                .padding(.vertical, FlashTokens.spacingXSmall)
                .background(
                    FlashColors.quickCellContainer,
                    in: RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous)
                )
                .overlay {
                    if showShimmer {
                        FlashShimmerBlock()
                            .clipShape(
                                RoundedRectangle(
                                    cornerRadius: FlashTokens.smallCornerRadius,
                                    style: .continuous
                                )
                            )
                    }
                }
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(contentDescription ?? "")
    }
}

/// 出水中设备格扫光底：斜向高光循环扫过。
struct FlashShimmerBlock: View {
    @State private var phase: CGFloat = -1

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            LinearGradient(
                gradient: Gradient(colors: [
                    Color.clear,
                    FlashColors.onSurface.opacity(0.12),
                    Color.clear,
                ]),
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            .frame(width: width * 0.6)
            .offset(x: phase * width * 1.4)
            .onAppear {
                phase = -1
                withAnimation(.linear(duration: 1.2).repeatForever(autoreverses: false)) {
                    phase = 1
                }
            }
        }
        .allowsHitTesting(false)
    }
}