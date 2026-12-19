import Combine
import Foundation
import UIKit

/// 单行账号输入：学号 + 密码。
struct ShowerPairInput: Equatable {
    var studentId: String = ""
    var password: String = ""
}

/// 设置分区 UI 状态；登录态以已保存账号会话为准，账密组以草稿为准。
struct ShowerSettingsUiState: Equatable {
    var isLoggedIn: Bool = false
    var accountLabel: String = ""
    var accountId: String = ""
    var pairInputs: [ShowerPairInput] = []
    var isSaving: Bool = false

    var canSave: Bool {
        !isSaving
    }
}

/// 设置分区用户操作。
enum ShowerSettingsAction {
    case studentIdChange(index: Int, value: String)
    case passwordChange(index: Int, value: String)
    case addPair
    case removePair(index: Int)
    case reorderPair(from: Int, to: Int)
    case saveCredentials
    case login
    case logout
}

/// 浴室设置分区 ViewModel：账号登录/退出与账密组保存互不携带对方数据。
@MainActor
final class ShowerSettingsViewModel: ObservableObject {
    static let saveMessage = "已保存"
    static let saveFailedMessage = "保存失败，请重试"
    static let loginFailedMessage = "登录失败，请重试"
    static let logoutMessage = "已退出登录"
    static let logoutFailedMessage = "退出登录失败，请重试"
    static let copiedMessage = "已复制"

    private let logger = FlashLogger(name: "ShowerSettingsViewModel")
    private let repository: ShowerRepository
    private let authRepository: ShowerAuthRepository

    /// 一次性用户消息（Toast 通道，不回放）。
    let messages = PassthroughSubject<String, Never>()

    /// 需要交给系统浏览器打开的账号中心授权地址。
    let browserUrls = PassthroughSubject<String, Never>()

    @Published private(set) var uiState: ShowerSettingsUiState

    private struct Draft {
        var pairInputs: [ShowerPairInput] = []
        var isSaving: Bool = false

        /// 学号与密码齐备的行才进入持久化；学号去除首尾空白。
        func completedPairs() -> [ShowerCredentialPair] {
            pairInputs.compactMap { pair in
                guard let studentId = pair.studentId.trimmedNonBlank,
                      ShowerCredentials.isValidPassword(pair.password) else {
                    return nil
                }
                return ShowerCredentialPair(studentId: studentId, password: pair.password)
            }
        }

        func copyAt(_ index: Int, _ transform: (ShowerPairInput) -> ShowerPairInput) -> Draft {
            var updated = self
            updated.pairInputs = pairInputs.enumerated().map { currentIndex, pair in
                currentIndex == index ? transform(pair) : pair
            }
            return updated
        }

        /// 行移动：from 移出到 to（越界或原位返回原值）。
        func withMoved(from: Int, to: Int) -> Draft {
            if from < 0 || from >= pairInputs.count || to < 0 || to >= pairInputs.count || from == to {
                return self
            }
            var pairs = pairInputs
            let item = pairs.remove(at: from)
            pairs.insert(item, at: to)
            var updated = self
            updated.pairInputs = pairs
            return updated
        }

        static func from(credentials: ShowerCredentials) -> Draft {
            Draft(
                pairInputs: credentials.pairs.map { pair in
                    ShowerPairInput(studentId: pair.studentId, password: pair.password)
                }
            )
        }
    }

    private var draft: Draft
    private var observationTasks: [Task<Void, Never>] = []

    init(repository: ShowerRepository, authRepository: ShowerAuthRepository) {
        self.repository = repository
        self.authRepository = authRepository
        self.draft = Draft.from(credentials: repository.credentials.value)
        self.uiState = Self.makeUiState(
            session: authRepository.session.value,
            draft: Draft.from(credentials: repository.credentials.value)
        )
        startObserving()
    }

    deinit {
        observationTasks.forEach { $0.cancel() }
    }

    private func startObserving() {
        observationTasks.append(
            Task { [weak self] in
                guard let messages = self?.authRepository.messages else { return }
                for await message in messages.values {
                    if Task.isCancelled { break }
                    guard let self else { break }
                    self.showMessage(message)
                }
            }
        )
        observationTasks.append(
            Task { [weak self] in
                guard let credentials = self?.repository.credentials else { return }
                for await _ in credentials.values {
                    if Task.isCancelled { break }
                    guard let self else { break }
                    self.publishState()
                }
            }
        )
        observationTasks.append(
            Task { [weak self] in
                guard let session = self?.authRepository.session else { return }
                for await _ in session.values {
                    if Task.isCancelled { break }
                    guard let self else { break }
                    self.publishState()
                }
            }
        )
    }

    private static func makeUiState(session: ShowerAuthSession, draft: Draft) -> ShowerSettingsUiState {
        ShowerSettingsUiState(
            isLoggedIn: session.isLoggedIn,
            accountLabel: session.accountLabel,
            accountId: session.subject,
            pairInputs: draft.pairInputs,
            isSaving: draft.isSaving
        )
    }

    private func publishState() {
        uiState = Self.makeUiState(session: authRepository.session.value, draft: draft)
    }

    /// 一次性用户消息（Toast 通道，不回放）。
    func showMessage(_ message: String) {
        messages.send(message)
    }

    /// 账号 ID 行是否可点击复制：已登录且账号 ID 非空。
    var canCopyAccountId: Bool {
        uiState.isLoggedIn && uiState.accountId.trimmedNonBlank != nil
    }

    /// 复制完整账号 ID 并提示「已复制」。
    func copyAccountId() {
        guard uiState.isLoggedIn, uiState.accountId.trimmedNonBlank != nil else { return }
        UIPasteboard.general.string = uiState.accountId
        showMessage(Self.copiedMessage)
    }

    func onAction(_ action: ShowerSettingsAction) {
        switch action {
        case .studentIdChange(let index, let value):
            draft = draft.copyAt(index) { pair in
                var updated = pair
                updated.studentId = value
                return updated
            }
            publishState()
        case .passwordChange(let index, let value):
            let normalized = ShowerCredentials.normalizePasswordInput(value)
            draft = draft.copyAt(index) { pair in
                var updated = pair
                updated.password = normalized
                return updated
            }
            publishState()
        case .addPair:
            var updated = draft
            updated.pairInputs.append(ShowerPairInput())
            draft = updated
            publishState()
        case .removePair(let index):
            guard draft.pairInputs.indices.contains(index) else { return }
            var updated = draft
            updated.pairInputs.remove(at: index)
            draft = updated
            publishState()
        case .reorderPair(let from, let to):
            draft = draft.withMoved(from: from, to: to)
            publishState()
        case .saveCredentials:
            savePairs()
        case .login:
            login()
        case .logout:
            logout()
        }
    }

    /// 生成授权地址并交给界面打开系统浏览器。
    private func login() {
        Task { [weak self] in
            guard let self else { return }
            try? await OperationTrace.run(logger: self.logger, action: "shower-settings-login") {
                switch self.authRepository.beginAuthorization() {
                case .success(let url):
                    self.browserUrls.send(url)
                    OperationTrace.success(self.logger, "shower authorization url emitted")
                case .failure(let error):
                    self.showMessage(Self.loginFailedMessage)
                    OperationTrace.failure(self.logger, error, "shower authorization url build failed")
                }
            }
        }
    }

    /// 退出登录：清除已保存账号会话；账密组保留。
    private func logout() {
        Task { [weak self] in
            guard let self else { return }
            try? await OperationTrace.run(logger: self.logger, action: "shower-settings-logout") {
                do {
                    try await self.authRepository.logout()
                    self.showMessage(Self.logoutMessage)
                    OperationTrace.success(self.logger, "shower session cleared")
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    self.showMessage(Self.logoutFailedMessage)
                    OperationTrace.failure(self.logger, error, "shower session clear failed")
                }
            }
        }
    }

    /// 保存账密组草稿；账号会话不在此入口变更（登录独占）。
    private func savePairs() {
        if draft.isSaving {
            return
        }
        let form = draft
        draft.isSaving = true
        publishState()
        Task { [weak self] in
            guard let self else { return }
            defer {
                self.draft.isSaving = false
                self.publishState()
            }
            try? await OperationTrace.run(logger: self.logger, action: "shower-settings-save") {
                do {
                    try await self.repository.saveCredentials(
                        ShowerCredentials(pairs: form.completedPairs())
                    )
                    self.showMessage(Self.saveMessage)
                    OperationTrace.success(self.logger, "shower credential pairs saved")
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    self.showMessage(Self.saveFailedMessage)
                    OperationTrace.failure(self.logger, error, "shower credential pairs save failed")
                }
            }
        }
    }
}