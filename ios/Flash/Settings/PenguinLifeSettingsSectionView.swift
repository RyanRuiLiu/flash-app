import SwiftUI
import UIKit

/// 胖乖生活设置分区：登录配置（验证码 / Token）与退出登录。
struct PenguinLifeSettingsSectionView: View {
    @ObservedObject var viewModel: PenguinLifeSettingsViewModel
    @State private var selectedMethod: LoginMethod = .sms

    init(viewModel: PenguinLifeSettingsViewModel) {
        self.viewModel = viewModel
    }

    var body: some View {
        Section {
            Toggle(
                "使用积分抵扣",
                isOn: Binding(
                    get: { viewModel.usePointsDiscount },
                    set: { viewModel.setUsePointsDiscount($0) }
                )
            )
            .tint(FlashColors.accent)
            if viewModel.uiState.isLoggedIn {
                loggedInRows
            } else {
                loginMethods
            }
        } header: {
            Text("胖乖生活")
        }
    }

    private var logoutConfirmBinding: Binding<Bool> {
        Binding(
            get: { viewModel.uiState.isLogoutConfirmVisible },
            set: { visible in
                if !visible {
                    viewModel.dismissLogout()
                }
            }
        )
    }

    private var phoneBinding: Binding<String> {
        Binding(
            get: { viewModel.uiState.phoneInput },
            set: { value in
                let digits = Self.asciiDigits(value)
                viewModel.onLoginFieldChange(field: .phone, value: String(digits.prefix(Self.phoneLengthMax)))
            }
        )
    }

    private var verifyBinding: Binding<String> {
        Binding(
            get: { viewModel.uiState.verifyInput },
            set: { value in
                viewModel.onLoginFieldChange(field: .verify, value: Self.asciiDigits(value))
            }
        )
    }

    private var tokenBinding: Binding<String> {
        Binding(
            get: { viewModel.uiState.tokenInput },
            set: { viewModel.onLoginFieldChange(field: .token, value: $0) }
        )
    }

    @ViewBuilder
    private var loggedInRows: some View {
        let session = viewModel.uiState.session
        LabeledContent("当前账号", value: session.phone.trimmedNonBlank ?? "已登录")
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
            viewModel.requestLogout()
        }
        .frame(maxWidth: .infinity)
        .confirmationDialog(
            "退出登录",
            isPresented: logoutConfirmBinding,
            titleVisibility: .visible
        ) {
            Button("注销服务端会话并清除本地", role: .destructive) {
                viewModel.confirmLogout()
            }
            Button("仅清除本地登录信息") {
                viewModel.confirmClearLocalSession()
            }
            Button("取消", role: .cancel) {
                viewModel.dismissLogout()
            }
        } message: {
            Text("注销服务端会话并清除本地：本机登录信息清除，服务端 Token 一并失效。\n仅清除本地登录信息：服务端 Token 仍可能有效。")
        }
    }

    @ViewBuilder
    private var loginMethods: some View {
        Picker("登录方式", selection: $selectedMethod) {
            ForEach(LoginMethod.allCases, id: \.self) { method in
                Text(method.label).tag(method)
            }
        }
        .pickerStyle(.segmented)
        switch selectedMethod {
        case .sms:
            smsForm
        case .token:
            tokenForm
        }
    }

    @ViewBuilder
    private var smsForm: some View {
        LabeledContent("手机号") {
            TextField("11 位手机号", text: phoneBinding)
                .keyboardType(.phonePad)
                .textContentType(.telephoneNumber)
                .multilineTextAlignment(.trailing)
        }
        HStack(spacing: FlashTokens.spacingMedium) {
            TextField("验证码", text: verifyBinding)
                .keyboardType(.numberPad)
                .textContentType(.oneTimeCode)
            sendCodeAction
        }
        loginButton(
            title: viewModel.uiState.isLoggingIn ? "登录中…" : "登录",
            isLoading: viewModel.uiState.isLoggingIn,
            enabled: viewModel.uiState.phoneInput.count == Self.phoneLengthMax
                && viewModel.uiState.verifyInput.trimmedNonBlank != nil
                && !viewModel.uiState.isLoggingIn
        ) {
            viewModel.login()
        }
    }

    private var sendCodeAction: some View {
        let cooldown = viewModel.uiState.sendCodeCooldownSeconds
        let enabled = viewModel.uiState.phoneInput.count == Self.phoneLengthMax
            && cooldown == 0
            && !viewModel.uiState.isSendingCode
        return Button {
            viewModel.sendLoginCode()
        } label: {
            Text(cooldown > 0 ? "\(cooldown)s" : "获取验证码")
                .monospacedDigit()
                .frame(minWidth: 84, alignment: .trailing)
        }
        .buttonStyle(.borderless)
        .disabled(!enabled)
    }

    @ViewBuilder
    private var tokenForm: some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            TextField("Token", text: tokenBinding)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            if viewModel.uiState.tokenInput.isEmpty {
                Button("粘贴") {
                    let pasted = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                    viewModel.onLoginFieldChange(field: .token, value: pasted)
                }
                .buttonStyle(.borderless)
            } else {
                Button("清除") {
                    viewModel.onLoginFieldChange(field: .token, value: "")
                }
                .buttonStyle(.borderless)
            }
        }
        loginButton(
            title: viewModel.uiState.isImporting ? "登录中…" : "登录",
            isLoading: viewModel.uiState.isImporting,
            enabled: viewModel.uiState.tokenInput.trimmedNonBlank != nil && !viewModel.uiState.isImporting
        ) {
            viewModel.importToken()
        }
    }

    private func loginButton(
        title: String,
        isLoading: Bool,
        enabled: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: FlashTokens.spacingXSmall) {
                if isLoading {
                    ProgressView()
                        .controlSize(.small)
                        .tint(FlashColors.onAccent)
                }
                Text(title)
            }
            .font(FlashTypography.labelLarge)
            .foregroundStyle(FlashColors.onAccent)
            .frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
        .buttonBorderShape(.capsule)
        .tint(FlashColors.accent)
        .disabled(!enabled)
    }

    private enum LoginMethod: CaseIterable, Hashable {
        case sms
        case token

        var label: String {
            switch self {
            case .sms:
                return "验证码登录"
            case .token:
                return "Token 登录"
            }
        }
    }

    private static func asciiDigits(_ value: String) -> String {
        String(value.unicodeScalars.filter { $0.value >= 48 && $0.value <= 57 })
    }

    private static let phoneLengthMax = 11
}