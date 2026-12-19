import Combine
import Foundation

/// 设置页胖乖生活分区的界面状态。
struct PenguinLifeSettingsUiState: Equatable {
    var session: PenguinLifeSession = PenguinLifeSession()
    var sendCodeCooldownSeconds: Int = 0
    var isSendingCode: Bool = false
    var isLoggingIn: Bool = false
    var isImporting: Bool = false
    var isLogoutConfirmVisible: Bool = false
    var phoneInput: String = ""
    var verifyInput: String = ""
    var tokenInput: String = ""

    var isLoggedIn: Bool {
        session.isLoggedIn
    }
}

/// 登录表单字段标识。
enum PenguinLifeLoginField {
    case phone
    case verify
    case token
}

/// 设置页胖乖生活分区：仅读本地会话，进入页面零网络请求；
/// 每个异步操作只作用于自己的控件，互不阻塞。
@MainActor
final class PenguinLifeSettingsViewModel: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeSettingsViewModel")
    private let sessionRepository: PenguinLifeSessionRepository
    private let sessionHolder: PenguinLifeSessionHolder
    private let devicePreferences: PenguinLifeDevicePreferences
    private let waterRepository: PenguinLifeWaterRepository

    @Published private(set) var uiState: PenguinLifeSettingsUiState
    /// 使用积分抵扣开关（设备开阀 promotions 第三项取值）。
    @Published private(set) var usePointsDiscount: Bool
    private var cooldownTask: Task<Void, Never>?

    init(
        sessionRepository: PenguinLifeSessionRepository,
        sessionHolder: PenguinLifeSessionHolder,
        devicePreferences: PenguinLifeDevicePreferences,
        waterRepository: PenguinLifeWaterRepository
    ) {
        self.sessionRepository = sessionRepository
        self.sessionHolder = sessionHolder
        self.devicePreferences = devicePreferences
        self.waterRepository = waterRepository
        self.uiState = PenguinLifeSettingsUiState(session: sessionHolder.session)
        self.usePointsDiscount = devicePreferences.usePointsDiscount
    }

    /// 切换积分抵扣开关。
    func setUsePointsDiscount(_ value: Bool) {
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "penguinlife-points-toggle") {
                    self.devicePreferences.setUsePointsDiscount(value)
                    self.usePointsDiscount = value
                    OperationTrace.success(self.logger, "points discount set to \(value)")
                }
            } catch {
                self.showMessage("设置保存失败，请重试")
                OperationTrace.failure(self.logger, error, "points discount save failed")
            }
        }
    }

    /// 发送登录验证码并开始 60 秒冷却；仅作用于发送按钮。
    func sendLoginCode() {
        guard !uiState.isSendingCode else { return }
        let phone = uiState.phoneInput
        if phone.trimmedNonBlank == nil {
            showMessage("请输入手机号")
            return
        }
        uiState.isSendingCode = true
        Task { [weak self] in
            guard let self else { return }
            defer { self.uiState.isSendingCode = false }
            do {
                try await OperationTrace.run(logger: self.logger, action: "penguinlife-send-code") {
                    do {
                        try await self.sessionRepository.sendLoginCode(phone: phone)
                        self.startCooldown()
                        OperationTrace.success(self.logger, "login code sent")
                    } catch {
                        self.showMessage(penguinLifeUserMessage(error))
                        OperationTrace.failure(self.logger, error, "send login code failed")
                    }
                }
            } catch {
                // OperationTrace 已记录失败。
            }
        }
    }

    /// 短信验证码登录；成功后同步本地会话状态。
    func login() {
        guard !uiState.isLoggingIn else { return }
        let phone = uiState.phoneInput
        let verify = uiState.verifyInput
        if phone.trimmedNonBlank == nil || verify.trimmedNonBlank == nil {
            showMessage("请输入手机号与验证码")
            return
        }
        uiState.isLoggingIn = true
        Task { [weak self] in
            guard let self else { return }
            defer { self.uiState.isLoggingIn = false }
            do {
                try await OperationTrace.run(logger: self.logger, action: "penguinlife-login") {
                    do {
                        try await self.sessionRepository.login(phone: phone, verify: verify)
                        self.uiState.session = self.sessionHolder.session
                        self.uiState.verifyInput = ""
                        OperationTrace.success(self.logger, "login completed")
                    } catch {
                        self.showMessage(penguinLifeUserMessage(error))
                        OperationTrace.failure(self.logger, error, "login failed")
                    }
                }
            } catch {
                // OperationTrace 已记录失败。
            }
        }
    }

    /// 导入既有 token 登录；成功后同步本地会话状态。
    func importToken() {
        guard !uiState.isImporting else { return }
        let token = uiState.tokenInput
        guard let trimmedToken = token.trimmedNonBlank else {
            showMessage("请输入 Token")
            return
        }
        uiState.isImporting = true
        Task { [weak self] in
            guard let self else { return }
            defer { self.uiState.isImporting = false }
            do {
                try await OperationTrace.run(logger: self.logger, action: "penguinlife-import-token") {
                    do {
                        try await self.sessionRepository.importSession(token: trimmedToken)
                        self.uiState.session = self.sessionHolder.session
                        OperationTrace.success(self.logger, "token imported")
                    } catch {
                        self.showMessage(penguinLifeUserMessage(error))
                        OperationTrace.failure(self.logger, error, "token import failed")
                    }
                }
            } catch {
                // OperationTrace 已记录失败。
            }
        }
    }

    /// 请求退出登录：弹出确认底部弹层。
    func requestLogout() {
        uiState.isLogoutConfirmVisible = true
    }

    /// 取消退出登录。
    func dismissLogout() {
        uiState.isLogoutConfirmVisible = false
    }

    /// 确认：注销服务端会话并清除本地；token 已作废，登录输入清空。
    func confirmLogout() {
        cancelCooldown()
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "penguinlife-logout") {
                    var releaseError: Error?
                    do {
                        try await self.sessionRepository.logout()
                    } catch {
                        releaseError = error
                        OperationTrace.subEvent(
                            self.logger,
                            "penguinlife-logout-release",
                            "failure",
                            "server logout failed: \(OperationTrace.describe(error))"
                        )
                    }
                    if let releaseError {
                        self.showMessage(penguinLifeUserMessage(releaseError) + "，已清除本地登录信息")
                    } else {
                        self.showMessage("已退出登录")
                    }
                    await self.waterRepository.clearCaches()
                    self.uiState = PenguinLifeSettingsUiState()
                    OperationTrace.success(self.logger, "logout completed")
                }
            } catch {
                // OperationTrace 已记录失败。
            }
        }
    }

    /// 确认：仅清除本地登录信息；服务端 token 仍有效，Token 登录框预填原 token。
    func confirmClearLocalSession() {
        cancelCooldown()
        Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "penguinlife-clear-session") {
                    let token = self.uiState.session.token
                    do {
                        try self.sessionRepository.clearLocalSession()
                    } catch {
                        self.showMessage("清除失败，请重试")
                        OperationTrace.failure(self.logger, error, "local session clear failed")
                        return
                    }
                    await self.waterRepository.clearCaches()
                    self.showMessage("已清除本地登录信息")
                    self.uiState = PenguinLifeSettingsUiState(tokenInput: token)
                    OperationTrace.success(self.logger, "local session cleared")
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

    /// 登录表单字段输入。
    func onLoginFieldChange(field: PenguinLifeLoginField, value: String) {
        switch field {
        case .phone:
            uiState.phoneInput = value
        case .verify:
            uiState.verifyInput = value
        case .token:
            uiState.tokenInput = value
        }
    }

    private func cancelCooldown() {
        cooldownTask?.cancel()
        cooldownTask = nil
    }

    private func startCooldown() {
        cancelCooldown()
        cooldownTask = Task { [weak self] in
            guard let self else { return }
            for remaining in stride(from: Self.cooldownSeconds, through: 1, by: -1) {
                if Task.isCancelled { return }
                self.uiState.sendCodeCooldownSeconds = remaining
                try? await Task.sleep(nanoseconds: UInt64(Self.cooldownTickMillis) * 1_000_000)
                if Task.isCancelled { return }
            }
            self.uiState.sendCodeCooldownSeconds = 0
        }
    }

    private static let cooldownSeconds = 60
    private static let cooldownTickMillis = 1_000
}