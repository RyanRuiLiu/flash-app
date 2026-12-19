import Combine
import Foundation

/// 设置页星火助手分区的界面状态。
struct XinghuoSettingsUiState: Equatable {
    var enabled: Bool = false
    var session: XinghuoSession = XinghuoSession()
    var accountInput: String = ""
    var passwordInput: String = ""
    var isLoggingIn: Bool = false

    var isLoggedIn: Bool {
        session.isLoggedIn
    }
}

/// 设置页星火助手分区：仅读本地配置与会话，进入页面零网络请求；
/// 登录与退出只作用于本分区控件。
@MainActor
final class XinghuoSettingsViewModel: ObservableObject {
    private let logger = FlashLogger(name: "XinghuoSettingsViewModel")
    private let repository: XinghuoRepository

    @Published private(set) var uiState: XinghuoSettingsUiState

    init(repository: XinghuoRepository) {
        self.repository = repository
        let settings = repository.settings
        self.uiState = XinghuoSettingsUiState(
            enabled: settings.enabled,
            session: settings.session
        )
    }

    /// 切换启用开关（持久化）。
    func onEnabledChange(_ enabled: Bool) {
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "xinghuo-toggle") {
                    self.repository.setEnabled(enabled)
                    self.uiState.enabled = self.repository.settings.enabled
                    OperationTrace.success(self.logger, "xinghuo enabled set to \(enabled)")
                }
            } catch is CancellationError {
                // OperationTrace 已记录取消。
            } catch {
                self.showMessage(Self.enableSaveFailedMessage)
                OperationTrace.failure(self.logger, error, "xinghuo enable save failed")
            }
        }
    }

    /// 登录账号输入。
    func onAccountChange(_ value: String) {
        uiState.accountInput = value
    }

    /// 登录密码输入。
    func onPasswordChange(_ value: String) {
        uiState.passwordInput = value
    }

    /// 账密登录；成功后界面切换到已登录行。
    func login() {
        let account = uiState.accountInput
        let password = uiState.passwordInput
        guard account.trimmedNonBlank != nil, password.trimmedNonBlank != nil, !uiState.isLoggingIn else {
            return
        }
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "xinghuo-login") {
                    self.uiState.isLoggingIn = true
                    do {
                        try await self.repository.login(account: account, password: password)
                        self.uiState.session = self.repository.settings.session
                        OperationTrace.success(self.logger, "xinghuo login completed")
                    } catch is CancellationError {
                        self.uiState.isLoggingIn = false
                        throw CancellationError()
                    } catch {
                        self.showMessage(xinghuoUserMessage(error))
                        OperationTrace.failure(self.logger, error, "xinghuo login failed")
                    }
                    self.uiState.isLoggingIn = false
                }
            } catch {
                // OperationTrace 已记录失败。
            }
        }
    }

    /// 退出登录：清除本地登录信息，登录表单清空。
    func logout() {
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "xinghuo-logout") {
                    do {
                        try self.repository.logout()
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        self.showMessage(Self.logoutFailedMessage)
                        OperationTrace.failure(self.logger, error, "xinghuo logout failed")
                        return
                    }
                    self.showMessage(Self.logoutMessage)
                    self.uiState.accountInput = ""
                    self.uiState.passwordInput = ""
                    self.uiState.isLoggingIn = false
                    self.uiState.enabled = self.repository.settings.enabled
                    self.uiState.session = self.repository.settings.session
                    OperationTrace.success(self.logger, "xinghuo logout completed")
                }
            } catch {
                // OperationTrace 已记录失败。
            }
        }
    }

    /// 复制成功等瞬时提示，复用 Toast 通道。
    func showMessage(_ message: String) {
        FlashToastCenter.shared.show(message)
    }

    private static let enableSaveFailedMessage = "设置保存失败，请重试"
    private static let logoutMessage = "已退出登录"
    private static let logoutFailedMessage = "退出登录失败，请重试"
}