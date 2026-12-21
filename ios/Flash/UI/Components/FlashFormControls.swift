import SwiftUI

/// 主操作按钮（实心胶囊）：不可用时降低容器与内容对比度。
struct FlashFilledButton: View {
    let label: String
    var enabled: Bool = true
    var containerColor: Color = FlashColors.primary
    var contentColor: Color = FlashColors.onPrimary
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                .font(FlashTypography.labelLarge)
                .foregroundStyle(enabled ? contentColor : FlashColors.onSurface.opacity(0.38))
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(
                    enabled ? containerColor : FlashColors.onSurface.opacity(0.12),
                    in: Capsule()
                )
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}

/// 次要操作按钮（描边胶囊）。
struct FlashOutlinedButton: View {
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                .font(FlashTypography.labelLarge)
                .foregroundStyle(FlashColors.primary)
                .padding(.horizontal, FlashTokens.spacingMedium)
                .frame(minHeight: 36)
                .overlay(
                    Capsule().strokeBorder(FlashColors.outlineVariant, lineWidth: 1)
                )
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

/// 带标题的圆角输入框，可选尾部操作控件。
struct FlashOutlinedField<Trailing: View>: View {
    let label: String
    @Binding var text: String
    var keyboardType: UIKeyboardType = .default
    var isSecure: Bool = false
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(FlashTypography.labelMedium)
                .foregroundStyle(FlashColors.onSurfaceVariant)
            HStack(spacing: FlashTokens.spacingXSmall) {
                Group {
                    if isSecure {
                        SecureField("", text: $text)
                            .keyboardType(keyboardType)
                    } else {
                        TextField("", text: $text)
                            .keyboardType(keyboardType)
                    }
                }
                .font(FlashTypography.bodyLarge)
                .foregroundStyle(FlashColors.onSurface)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                trailing()
            }
            .padding(.horizontal, FlashTokens.spacingMedium)
            .frame(minHeight: 48)
            .background(
                FlashColors.surfaceContainerLowest,
                in: RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: FlashTokens.smallCornerRadius, style: .continuous)
                    .strokeBorder(FlashColors.outlineVariant, lineWidth: 1)
            )
        }
    }
}

extension FlashOutlinedField where Trailing == EmptyView {
    init(
        label: String,
        text: Binding<String>,
        keyboardType: UIKeyboardType = .default,
        isSecure: Bool = false
    ) {
        self.label = label
        self._text = text
        self.keyboardType = keyboardType
        self.isSecure = isSecure
        self.trailing = { EmptyView() }
    }
}