import XCTest
@testable import Flash

@MainActor
final class XinghuoSettingsViewModelTests: XCTestCase {
    private func waitUntil(
        timeout: TimeInterval = 10,
        _ condition: @escaping @MainActor () -> Bool
    ) async {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if condition() { return }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("condition not met within \(timeout)s")
    }

    func testInitialStateReadsRepositorySettings() {
        let repository = FakeSettingsRepository()
        repository.settings = XinghuoSettingsState(
            enabled: true,
            session: XinghuoSession(token: "tk", account: "a1")
        )
        let viewModel = XinghuoSettingsViewModel(repository: repository)
        XCTAssertTrue(viewModel.uiState.enabled)
        XCTAssertTrue(viewModel.uiState.isLoggedIn)
        XCTAssertEqual(viewModel.uiState.session.account, "a1")
    }

    func testEnabledChangePersistsAndUpdatesState() async {
        let repository = FakeSettingsRepository()
        let viewModel = XinghuoSettingsViewModel(repository: repository)
        viewModel.onEnabledChange(true)
        await waitUntil { viewModel.uiState.enabled }
        XCTAssertTrue(repository.settings.enabled)
    }

    func testLoginSuccessUpdatesSessionAndStopsLoading() async {
        let repository = FakeSettingsRepository()
        let viewModel = XinghuoSettingsViewModel(repository: repository)
        viewModel.onAccountChange("a1")
        viewModel.onPasswordChange("pw")
        viewModel.login()
        await waitUntil { !viewModel.uiState.isLoggingIn && viewModel.uiState.isLoggedIn }
        XCTAssertEqual(repository.loginAccounts, ["a1"])
        XCTAssertEqual(repository.loginPasswords, ["pw"])
        XCTAssertEqual(viewModel.uiState.session, XinghuoSession(token: "tk-login", account: "a1"))
    }

    func testLoginFailureShowsServerMessageAndStopsLoading() async {
        let repository = FakeSettingsRepository()
        repository.loginError = XinghuoError.business("账号或密码错误")
        let viewModel = XinghuoSettingsViewModel(repository: repository)
        viewModel.onAccountChange("a1")
        viewModel.onPasswordChange("pw")
        viewModel.login()
        await waitUntil { repository.loginAccounts.count == 1 && !viewModel.uiState.isLoggingIn }
        XCTAssertFalse(viewModel.uiState.isLoggedIn)
        XCTAssertEqual(FlashToastCenter.shared.toast?.message, "账号或密码错误")
    }

    func testLoginIgnoresBlankInput() {
        let repository = FakeSettingsRepository()
        let viewModel = XinghuoSettingsViewModel(repository: repository)
        viewModel.onAccountChange("  ")
        viewModel.onPasswordChange("pw")
        viewModel.login()
        XCTAssertTrue(repository.loginAccounts.isEmpty)
    }

    func testLogoutClearsFormAndResetsSession() async {
        let repository = FakeSettingsRepository()
        repository.settings = XinghuoSettingsState(
            enabled: true,
            session: XinghuoSession(token: "tk", account: "a1")
        )
        let viewModel = XinghuoSettingsViewModel(repository: repository)
        viewModel.onAccountChange("draft-account")
        viewModel.onPasswordChange("draft-password")
        viewModel.logout()
        await waitUntil { !viewModel.uiState.isLoggedIn && viewModel.uiState.accountInput.isEmpty }
        XCTAssertEqual(repository.logoutCalls, 1)
        XCTAssertEqual(viewModel.uiState.passwordInput, "")
        XCTAssertTrue(viewModel.uiState.enabled)
        XCTAssertEqual(FlashToastCenter.shared.toast?.message, "已退出登录")
    }
}

private final class FakeSettingsRepository: XinghuoRepository {
    var settings = XinghuoSettingsState()
    private(set) var loginAccounts: [String] = []
    private(set) var loginPasswords: [String] = []
    private(set) var logoutCalls = 0
    var loginError: Error?

    func setEnabled(_ enabled: Bool) {
        settings.enabled = enabled
    }

    func login(account: String, password: String) async throws {
        loginAccounts.append(account)
        loginPasswords.append(password)
        if let loginError {
            throw loginError
        }
        settings.session = XinghuoSession(token: "tk-login", account: account)
    }

    func logout() throws {
        logoutCalls += 1
        settings.session = XinghuoSession()
    }

    func ensureSessionToken() async throws -> String {
        settings.session.token
    }

    func refreshSessionToken() async throws -> String {
        settings.session.token
    }
}