import SwiftUI
import UIKit

/// 星火助手设置分区：启用开关（默认关）+ 账密登录；已登录显示账号与 Token（点击复制）。
struct XinghuoSettingsSectionView: View {
    @ObservedObject var viewModel: XinghuoSettingsViewModel

    init(viewModel: XinghuoSettingsViewModel) {
        self.viewModel = viewModel
    }

    var body: some View {
        Section("星火助手") {
            Toggle(
                "启用星火助手",
                isOn: Binding(
                    get: { viewModel.uiState.enabled },
                    set: { viewModel.onEnabledChange($0) }
                )
            )
            .tint(FlashColors.accent)
            if viewModel.uiState.enabled {
                if viewModel.uiState.isLoggedIn {
                    loggedInRows
                } else {
                    loginForm
                }
            }
        }
    }

    private var accountBinding: Binding<String> {
        Binding(
            get: { viewModel.uiState.accountInput },
            set: { viewModel.onAccountChange($0) }
        )
    }

    private var passwordBinding: Binding<String> {
        Binding(
            get: { viewModel.uiState.passwordInput },
            set: { viewModel.onPasswordChange($0) }
        )
    }

    @ViewBuilder
    private var loggedInRows: some View {
        let session = viewModel.uiState.session
        LabeledContent("当前账号", value: session.account)
            .lineLimit(1)
        Button {
            let token = session.token
            guard token.trimmedNonBlank != nil else { return }
            UIPasteboard.general.string = token
            viewModel.showMessage("已复制")
        } label: {
            HStack(spacing: FlashTokens.spacingMedium) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Token")
                        .foregroundStyle(FlashColors.label)
                    Text(session.token)
                        .font(FlashTypography.bodyMedium)
                        .foregroundStyle(FlashColors.secondaryLabel)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
                Spacer(minLength: 0)
                Image(systemName: "doc.on.doc")
                    .foregroundStyle(FlashColors.secondaryLabel)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("复制 Token")
        Button("退出登录", role: .destructive) {
            viewModel.logout()
        }
        .frame(maxWidth: .infinity)
    }

    @ViewBuilder
    private var loginForm: some View {
        LabeledContent("账号") {
            TextField("请输入账号", text: accountBinding)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .multilineTextAlignment(.trailing)
        }
        LabeledContent("密码") {
            SecureField("请输入密码", text: passwordBinding)
                .multilineTextAlignment(.trailing)
        }
        Button {
            viewModel.login()
        } label: {
            HStack(spacing: FlashTokens.spacingXSmall) {
                if viewModel.uiState.isLoggingIn {
                    ProgressView()
                        .controlSize(.small)
                        .tint(FlashColors.onAccent)
                }
                Text(viewModel.uiState.isLoggingIn ? "登录中…" : "登录")
            }
            .font(FlashTypography.labelLarge)
            .foregroundStyle(FlashColors.onAccent)
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        .buttonBorderShape(.capsule)
        .tint(FlashColors.accent)
        .disabled(
            viewModel.uiState.accountInput.trimmedNonBlank == nil
                || viewModel.uiState.passwordInput.trimmedNonBlank == nil
                || viewModel.uiState.isLoggingIn
        )
    }
}