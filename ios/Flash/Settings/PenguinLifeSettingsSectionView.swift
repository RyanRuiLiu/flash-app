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
        VStack(alignment: .leading, spacing: 0) {
            Text("胖乖生活")
                .font(FlashTypography.titleSmall)
                .foregroundStyle(FlashColors.primary)
                .padding(.horizontal, FlashTokens.spacingLarge)
                .padding(.vertical, FlashTokens.spacingXSmall)
            pointsDiscountRow
            if viewModel.uiState.isLoggedIn {
                loggedInRows
            } else {
                loginMethods
            }
        }
        .sheet(isPresented: logoutConfirmBinding) {
            LogoutConfirmSheetView(
                onConfirmLogout: { viewModel.confirmLogout() },
                onClearLocal: { viewModel.confirmClearLocalSession() },
                onDismiss: { viewModel.dismissLogout() }
            )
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

    private var pointsDiscountRow: some View {
        HStack(spacing: FlashTokens.spacingMedium) {
            Text("使用积分抵扣")
                .font(FlashTypography.bodyLarge)
                .foregroundStyle(FlashColors.onSurface)
            Spacer(minLength: 0)
            Toggle(
                "",
                isOn: Binding(
                    get: { viewModel.usePointsDiscount },
                    set: { viewModel.setUsePointsDiscount($0) }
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
                Text(session.phone.trimmedNonBlank ?? "已登录")
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(FlashColors.onSurfaceVariant)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            Spacer(minLength: 0)
            FlashOutlinedButton(label: "退出登录") {
                viewModel.requestLogout()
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
                Text(viewModel.uiState.session.token)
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

    @ViewBuilder
    private var loginMethods: some View {
        Picker("登录方式", selection: $selectedMethod) {
            ForEach(LoginMethod.allCases, id: \.self) { method in
                Text(method.label).tag(method)
            }
        }
        .pickerStyle(.segmented)
        .padding(.horizontal, FlashTokens.spacingLarge)
        .padding(.vertical, FlashTokens.spacingXSmall)

        switch selectedMethod {
        case .sms:
            smsForm
        case .token:
            tokenForm
        }
    }

    private var smsForm: some View {
        VStack(alignment: .leading, spacing: FlashTokens.spacingXSmall) {
            FlashOutlinedField(
                label: "手机号",
                text: Binding(
                    get: { viewModel.uiState.phoneInput },
                    set: { value in
                        let digits = Self.asciiDigits(value)
                        viewModel.onLoginFieldChange(field: .phone, value: String(digits.prefix(Self.phoneLengthMax)))
                    }
                ),
                keyboardType: .phonePad
            )
            FlashOutlinedField(
                label: "验证码",
                text: Binding(
                    get: { viewModel.uiState.verifyInput },
                    set: { value in
                        viewModel.onLoginFieldChange(field: .verify, value: Self.asciiDigits(value))
                    }
                ),
                keyboardType: .numberPad
            ) {
                sendCodeAction
            }
            FlashFilledButton(
                label: viewModel.uiState.isLoggingIn ? "登录中…" : "登录",
                enabled: viewModel.uiState.phoneInput.count == Self.phoneLengthMax
                    && viewModel.uiState.verifyInput.trimmedNonBlank != nil
                    && !viewModel.uiState.isLoggingIn
            ) {
                viewModel.login()
            }
            .padding(.top, FlashTokens.spacingXSmall)
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .padding(.vertical, FlashTokens.spacingXSmall)
    }

    /// 获取验证码动作：宽度以最宽文案锚定，冷却倒计时切换时不抖动。
    private var sendCodeAction: some View {
        let cooldown = viewModel.uiState.sendCodeCooldownSeconds
        let enabled = viewModel.uiState.phoneInput.count == Self.phoneLengthMax
            && cooldown == 0
            && !viewModel.uiState.isSendingCode
        return Button {
            viewModel.sendLoginCode()
        } label: {
            ZStack {
                Text("获取验证码")
                    .opacity(0)
                Text(cooldown > 0 ? "\(cooldown)s" : "获取验证码")
            }
            .font(FlashTypography.labelLarge)
            .foregroundStyle(enabled ? FlashColors.primary : FlashColors.onSurface.opacity(0.38))
            .lineLimit(1)
            .frame(minHeight: 36)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    private var tokenForm: some View {
        VStack(alignment: .leading, spacing: FlashTokens.spacingXSmall) {
            FlashOutlinedField(
                label: "Token",
                text: Binding(
                    get: { viewModel.uiState.tokenInput },
                    set: { viewModel.onLoginFieldChange(field: .token, value: $0) }
                )
            ) {
                if viewModel.uiState.tokenInput.isEmpty {
                    fieldTextButton(label: "粘贴") {
                        let pasted = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                        viewModel.onLoginFieldChange(field: .token, value: pasted)
                    }
                } else {
                    fieldTextButton(label: "清除") {
                        viewModel.onLoginFieldChange(field: .token, value: "")
                    }
                }
            }
            FlashFilledButton(
                label: viewModel.uiState.isImporting ? "登录中…" : "登录",
                enabled: viewModel.uiState.tokenInput.trimmedNonBlank != nil && !viewModel.uiState.isImporting
            ) {
                viewModel.importToken()
            }
            .padding(.top, FlashTokens.spacingXSmall)
        }
        .padding(.horizontal, FlashTokens.spacingLarge)
        .padding(.vertical, FlashTokens.spacingXSmall)
    }

    private func fieldTextButton(label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(FlashTypography.labelLarge)
                .foregroundStyle(FlashColors.primary)
                .lineLimit(1)
                .frame(minHeight: 36)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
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

/// 退出登录确认底部弹层。
private struct LogoutConfirmSheetView: View {
    let onConfirmLogout: () -> Void
    let onClearLocal: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("退出登录")
                .font(.system(size: 24, weight: .semibold))
                .foregroundStyle(FlashColors.onSurface)
                .padding(.bottom, FlashTokens.spacingXSmall)
            Text("注销服务端会话并清除本地，本机登录信息清除，服务端 Token 一并失效\n仅清除本地登录信息，服务端 Token 仍可能有效")
                .font(FlashTypography.bodyMedium)
                .foregroundStyle(FlashColors.onSurfaceVariant)
                .padding(.bottom, FlashTokens.spacingXLarge)
            FlashFilledButton(
                label: "注销服务端会话并清除本地",
                containerColor: FlashColors.error,
                contentColor: FlashColors.onError
            ) {
                onConfirmLogout()
                onDismiss()
            }
            .padding(.bottom, FlashTokens.spacingXSmall)
            FlashFilledButton(
                label: "仅清除本地登录信息",
                containerColor: FlashColors.primary,
                contentColor: FlashColors.onPrimary
            ) {
                onClearLocal()
                onDismiss()
            }
            .padding(.bottom, FlashTokens.spacingXSmall)
            FlashFilledButton(
                label: "取消",
                enabled: true,
                containerColor: FlashColors.surfaceContainerLowest,
                contentColor: FlashColors.onSurface
            ) {
                onDismiss()
            }
            .overlay(
                Capsule().strokeBorder(FlashColors.outlineVariant, lineWidth: 1)
            )
        }
        .padding(.horizontal, FlashTokens.spacingXLarge)
        .padding(.top, FlashTokens.spacingXLarge)
        .padding(.bottom, FlashTokens.sheetContentBottomPadding)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(FlashColors.surfaceContainerLow)
    }
}