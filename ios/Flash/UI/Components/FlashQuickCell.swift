import SwiftUI

/// 设备格：容器 + 内容 + 原生按钮反馈。
struct FlashQuickCell<Content: View>: View {
    let contentDescription: String?
    let enabled: Bool
    let action: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        Group {
            if let contentDescription {
                button.accessibilityLabel(contentDescription)
            } else {
                button
            }
        }
    }

    private var button: some View {
        Button(action: action) {
            content()
                .frame(maxWidth: .infinity)
                .padding(.vertical, FlashTokens.spacingXSmall)
                .background(
                    FlashColors.fill,
                    in: RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous)
                )
                .contentShape(RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}