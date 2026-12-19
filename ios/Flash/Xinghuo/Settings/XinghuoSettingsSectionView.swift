import SwiftUI
import UIKit

/// 星火助手设置分区：启用开关（默认关）+ 账密登录；已登录显示账号与 Token（点击复制）。
struct XinghuoSettingsSectionView: View {
    @ObservedObject var viewModel: XinghuoSettingsViewModel

    init(viewModel: XinghuoSettingsViewModel) {
        self.viewModel = viewModel
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("星火助手")
                .font(FlashTypography.titleSmall)
                .foregroundStyle(FlashColors.primary)
                .padding(.horizontal, FlashTokens.spacingLarge)
                .padding(.vertical, FlashTokens.spacingXSmall)
            enabledRow
            if viewModel.uiState.enabled {
                if viewModel.uiState.isLoggedIn {
                    loggedInRows
                } else {
                    loginForm
                }
            }
        }
    }

    private var enabledRow: some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            Text("启用星火助手")
                .font(FlashTypography.bodyLarge)
                .foregroundStyle(FlashColors.onSurface)
            Spacer(minLength: 0)
            Toggle(
                "",
                isOn: Binding(
                    get: { viewModel.uiState.enabled },
                    set: { viewModel.onEnabledChange($0) }
                )
            )
            .labelsHidden()
            .tint(FlashColors.primary)
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .frame(minHeight: FlashTokens.listRowMinHeight)
    }

    @ViewBuilder
    private var loggedInRows: some View {
        let session = viewModel.uiState.session
        HStack(spacing: FlashTokens.spacingMedium) {
            VStack(alignment: .leading, spacing: 2) {
                Text("当前账号")
                    .font(FlashTypography.bodyLarge)
                    .foregroundStyle(FlashColors.onSurface)
                Text(session.account)
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            Spacer(minLength: 0)
            FlashOutlinedButton(label: "退出登录") {
                viewModel.logout()
            }
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .frame(minHeight: FlashTokens.listRowMinHeight)

        Button {
            let token = viewModel.uiState.session.token
            guard token.trimmedNonBlank != nil else { return }
            UIPasteboard.general.string = token
            viewModel.showMessage("已复制")
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text("Token")
                    .font(FlashTypography.bodyLarge)
                    .foregroundStyle(FlashColors.onSurface)
                Text(session.token)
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
    }

    private var loginForm: some View {
        VStack(alignment: .leading, spacing: FlashTokens.spacingXSmall) {
            FlashOutlinedField(
                label: "账号",
                text: Binding(
                    get: { viewModel.uiState.accountInput },
                    set: { viewModel.onAccountChange($0) }
                )
            )
            XinghuoSecureField(
                label: "密码",
                text: Binding(
                    get: { viewModel.uiState.passwordInput },
                    set: { viewModel.onPasswordChange($0) }
                )
            )
            FlashFilledButton(
                label: viewModel.uiState.isLoggingIn ? "登录中…" : "登录",
                enabled: viewModel.uiState.accountInput.trimmedNonBlank != nil
                    && viewModel.uiState.passwordInput.trimmedNonBlank != nil
                    && !viewModel.uiState.isLoggingIn
            ) {
                viewModel.login()
            }
            .padding(.top, FlashTokens.spacingXSmall)
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
    }
}

/// 与 `FlashOutlinedField` 同外观的密码输入框。
private struct XinghuoSecureField: View {
    let label: String
    @Binding var text: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(FlashTypography.labelMedium)
                .foregroundStyle(FlashColors.onSurfaceVariant)
            SecureField("", text: $text)
                .font(FlashTypography.bodyLarge)
                .foregroundStyle(FlashColors.onSurface)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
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