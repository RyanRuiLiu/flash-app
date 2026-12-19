import UIKit
import XCTest
@testable import Flash

/// 浴室设置分区 ViewModel 回归：草稿编辑、保存过滤、登录/退出与账号 ID 复制。
@MainActor
final class ShowerSettingsViewModelTests: XCTestCase {
    private static let accountId = "9f8e7d6c-1234-5678-90ab-cdef12345678"

    private struct SUT {
        let repository: ShowerFakeRepository
        let auth: ShowerFakeAuthRepository
        let viewModel: ShowerSettingsViewModel
        let inbox: ShowerMessageInbox
        let browserInbox: ShowerMessageInbox
    }

    private func loggedInSession(
        subject: String = ShowerSettingsViewModelTests.accountId
    ) -> ShowerAuthSession {
        ShowerAuthSession(
            accessToken: "token",
            refreshToken: "refresh",
            subject: subject,
            username: "ryan",
            name: "Ryan"
        )
    }

    private func makeSUT(
        session: ShowerAuthSession? = nil,
        credentials: ShowerCredentials = ShowerCredentials()
    ) -> SUT {
        let repository = ShowerFakeRepository()
        repository.credentials.send(credentials)
        let auth = ShowerFakeAuthRepository(session: session ?? loggedInSession())
        let viewModel = ShowerSettingsViewModel(repository: repository, authRepository: auth)
        let inbox = ShowerMessageInbox()
        inbox.observe(viewModel.messages)
        let browserInbox = ShowerMessageInbox()
        browserInbox.observe(viewModel.browserUrls)
        return SUT(
            repository: repository,
            auth: auth,
            viewModel: viewModel,
            inbox: inbox,
            browserInbox: browserInbox
        )
    }

    private func addPair(_ sut: SUT, studentId: String, password: String) {
        sut.viewModel.onAction(.addPair)
        let index = sut.viewModel.uiState.pairInputs.count - 1
        sut.viewModel.onAction(.studentIdChange(index: index, value: studentId))
        sut.viewModel.onAction(.passwordChange(index: index, value: password))
    }

    // MARK: - 初始状态与草稿

    func testInitialState_readsCredentialsAndSession() {
        let credentials = ShowerCredentials(
            pairs: [
                ShowerCredentialPair(studentId: "1001", password: "123456"),
                ShowerCredentialPair(studentId: "1002", password: "654321"),
            ]
        )
        let sut = makeSUT(credentials: credentials)
        XCTAssertTrue(sut.viewModel.uiState.isLoggedIn)
        XCTAssertEqual(sut.viewModel.uiState.accountLabel, "Ryan（ryan）")
        XCTAssertEqual(sut.viewModel.uiState.accountId, Self.accountId)
        XCTAssertEqual(
            sut.viewModel.uiState.pairInputs,
            [ShowerPairInput(studentId: "1001", password: "123456"),
             ShowerPairInput(studentId: "1002", password: "654321")]
        )
        XCTAssertFalse(sut.viewModel.uiState.isSaving)
        XCTAssertTrue(sut.viewModel.uiState.canSave)
    }

    func testInitialState_loggedOutHasEmptyAccountAndKeepsDraft() {
        let credentials = ShowerCredentials(
            pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")]
        )
        let sut = makeSUT(session: ShowerAuthSession(), credentials: credentials)
        XCTAssertFalse(sut.viewModel.uiState.isLoggedIn)
        XCTAssertEqual(sut.viewModel.uiState.accountLabel, "")
        XCTAssertEqual(sut.viewModel.uiState.accountId, "")
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.count, 1)
    }

    func testAddEditRemovePair_normalizesPassword() {
        let sut = makeSUT()
        addPair(sut, studentId: " 1001 ", password: "12a34b5678")
        XCTAssertEqual(
            sut.viewModel.uiState.pairInputs,
            [ShowerPairInput(studentId: " 1001 ", password: "123456")]
        )
        XCTAssertTrue(sut.repository.saveCalls.isEmpty)

        addPair(sut, studentId: "1002", password: "654321")
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.count, 2)

        sut.viewModel.onAction(.removePair(index: 0))
        XCTAssertEqual(
            sut.viewModel.uiState.pairInputs,
            [ShowerPairInput(studentId: "1002", password: "654321")]
        )
        sut.viewModel.onAction(.removePair(index: 9))
        sut.viewModel.onAction(.studentIdChange(index: 9, value: "x"))
        sut.viewModel.onAction(.passwordChange(index: 9, value: "123456"))
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.count, 1)
    }

    func testReorderPair_movesRowsAndIgnoresInvalidIndices() {
        let sut = makeSUT()
        addPair(sut, studentId: "1001", password: "123456")
        addPair(sut, studentId: "1002", password: "123456")
        addPair(sut, studentId: "1003", password: "123456")

        sut.viewModel.onAction(.reorderPair(from: 0, to: 2))
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.map { $0.studentId }, ["1002", "1003", "1001"])

        sut.viewModel.onAction(.reorderPair(from: 2, to: 0))
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.map { $0.studentId }, ["1001", "1002", "1003"])

        sut.viewModel.onAction(.reorderPair(from: 0, to: 0))
        sut.viewModel.onAction(.reorderPair(from: 5, to: 0))
        sut.viewModel.onAction(.reorderPair(from: 0, to: -1))
        sut.viewModel.onAction(.reorderPair(from: 0, to: 9))
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.map { $0.studentId }, ["1001", "1002", "1003"])
        XCTAssertTrue(sut.repository.saveCalls.isEmpty)
    }

    // MARK: - 保存

    func testSaveCredentials_trimsStudentIdFiltersIncompleteRowsAndPostsSaved() async {
        let sut = makeSUT()
        addPair(sut, studentId: " 1001 ", password: "123456")
        addPair(sut, studentId: "1002", password: "12345")
        addPair(sut, studentId: "   ", password: "123456")
        addPair(sut, studentId: "1003", password: "654321")

        sut.viewModel.onAction(.saveCredentials)

        let saved = await showerWaitUntil {
            sut.repository.saveCalls.count == 1 && sut.inbox.count == 1 && !sut.viewModel.uiState.isSaving
        }
        XCTAssertTrue(saved)
        XCTAssertEqual(
            sut.repository.saveCalls.first?.pairs,
            [
                ShowerCredentialPair(studentId: "1001", password: "123456"),
                ShowerCredentialPair(studentId: "1003", password: "654321"),
            ]
        )
        XCTAssertEqual(sut.inbox.messages, ["已保存"])
        XCTAssertTrue(sut.viewModel.uiState.canSave)
    }

    func testSaveCredentials_inFlightDisablesSaveAndSkipsReentrant() async {
        let sut = makeSUT(
            credentials: ShowerCredentials(
                pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")]
            )
        )
        let gate = ShowerTestGate()
        sut.repository.saveGate = gate

        sut.viewModel.onAction(.saveCredentials)
        XCTAssertTrue(sut.viewModel.uiState.isSaving)
        XCTAssertFalse(sut.viewModel.uiState.canSave)
        sut.viewModel.onAction(.saveCredentials)
        gate.open()

        let done = await showerWaitUntil {
            sut.repository.saveCalls.count == 1 && sut.inbox.count == 1 && !sut.viewModel.uiState.isSaving
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.repository.saveCalls.count, 1)
        XCTAssertEqual(sut.inbox.messages, ["已保存"])
    }

    func testSaveCredentials_snapshotIgnoresEditsMadeWhileSaving() async {
        let sut = makeSUT(
            credentials: ShowerCredentials(
                pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")]
            )
        )
        let gate = ShowerTestGate()
        sut.repository.saveGate = gate

        sut.viewModel.onAction(.saveCredentials)
        sut.viewModel.onAction(.studentIdChange(index: 0, value: "2002"))
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.first?.studentId, "2002")
        gate.open()

        let done = await showerWaitUntil {
            sut.repository.saveCalls.count == 1 && sut.inbox.count == 1 && !sut.viewModel.uiState.isSaving
        }
        XCTAssertTrue(done)
        XCTAssertEqual(
            sut.repository.saveCalls.first?.pairs,
            [ShowerCredentialPair(studentId: "1001", password: "123456")]
        )
        XCTAssertEqual(sut.viewModel.uiState.pairInputs.first?.studentId, "2002")
    }

    func testSaveCredentials_failurePostsMessageAndResetsSaving() async {
        let sut = makeSUT(
            credentials: ShowerCredentials(
                pairs: [ShowerCredentialPair(studentId: "1001", password: "123456")]
            )
        )
        sut.repository.saveResult = .failure(URLError(.timedOut))

        sut.viewModel.onAction(.saveCredentials)

        let done = await showerWaitUntil {
            sut.repository.saveCalls.count == 1 && sut.inbox.count == 1 && !sut.viewModel.uiState.isSaving
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["保存失败，请重试"])
        XCTAssertTrue(sut.viewModel.uiState.canSave)
    }

    // MARK: - 登录 / 退出

    func testLogin_successEmitsBrowserUrl() async {
        let sut = makeSUT()
        sut.auth.beginAuthorizationResult = .success("https://auth.ryanliu.cn/login/oauth/authorize?state=abc")

        sut.viewModel.onAction(.login)

        let emitted = await showerWaitUntil { sut.browserInbox.count == 1 }
        XCTAssertTrue(emitted)
        XCTAssertEqual(
            sut.browserInbox.messages,
            ["https://auth.ryanliu.cn/login/oauth/authorize?state=abc"]
        )
        XCTAssertEqual(sut.auth.beginAuthorizationCallCount, 1)
        XCTAssertTrue(sut.inbox.messages.isEmpty)
    }

    func testLogin_failurePostsLoginFailedMessage() async {
        let sut = makeSUT()
        sut.auth.beginAuthorizationResult = .failure(ShowerBusinessError("无法解析授权端点地址"))

        sut.viewModel.onAction(.login)

        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, ["登录失败，请重试"])
        XCTAssertTrue(sut.browserInbox.messages.isEmpty)
    }

    func testLogout_successPostsLoggedOutMessage() async {
        let sut = makeSUT()

        sut.viewModel.onAction(.logout)

        let done = await showerWaitUntil {
            sut.auth.logoutCallCount == 1 && sut.inbox.count == 1
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["已退出登录"])
    }

    func testLogout_failurePostsLogoutFailedMessage() async {
        let sut = makeSUT()
        sut.auth.logoutError = URLError(.timedOut)

        sut.viewModel.onAction(.logout)

        let done = await showerWaitUntil {
            sut.auth.logoutCallCount == 1 && sut.inbox.count == 1
        }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["退出登录失败，请重试"])
    }

    func testAuthRepositoryMessages_forwardedToViewModelMessages() async {
        let sut = makeSUT()
        try? await Task.sleep(nanoseconds: 30_000_000)

        sut.auth.messages.send("登录成功")

        let forwarded = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(forwarded)
        XCTAssertEqual(sut.inbox.messages, ["登录成功"])
    }

    // MARK: - 账号 ID 复制（最新行为）

    func testCopyAccountId_loggedIn_copiesFullValueAndPostsCopied() async {
        let sut = makeSUT()
        UIPasteboard.general.string = "old"
        XCTAssertTrue(sut.viewModel.canCopyAccountId)

        sut.viewModel.copyAccountId()

        XCTAssertEqual(UIPasteboard.general.string, Self.accountId)
        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, ["已复制"])
    }

    func testCopyAccountId_loggedOut_doesNothingEvenWithSubject() async {
        let sut = makeSUT(session: ShowerAuthSession(subject: "orphan-subject"))
        UIPasteboard.general.string = "sentinel"
        XCTAssertFalse(sut.viewModel.uiState.isLoggedIn)
        XCTAssertFalse(sut.viewModel.canCopyAccountId)

        sut.viewModel.copyAccountId()
        try? await Task.sleep(nanoseconds: 30_000_000)

        XCTAssertEqual(UIPasteboard.general.string, "sentinel")
        XCTAssertTrue(sut.inbox.messages.isEmpty)
    }

    func testCopyAccountId_loggedInButBlankAccountId_doesNothing() async {
        let sut = makeSUT(session: loggedInSession(subject: "   "))
        UIPasteboard.general.string = "sentinel"
        XCTAssertTrue(sut.viewModel.uiState.isLoggedIn)
        XCTAssertFalse(sut.viewModel.canCopyAccountId)

        sut.viewModel.copyAccountId()
        try? await Task.sleep(nanoseconds: 30_000_000)

        XCTAssertEqual(UIPasteboard.general.string, "sentinel")
        XCTAssertTrue(sut.inbox.messages.isEmpty)
    }

    func testShowMessage_copiedMessageChannel() async {
        let sut = makeSUT()
        sut.viewModel.showMessage("已复制")
        let posted = await showerWaitUntil { sut.inbox.count == 1 }
        XCTAssertTrue(posted)
        XCTAssertEqual(sut.inbox.messages, ["已复制"])
    }

    func testSessionChanges_updateLoginStateAndAccountId() async {
        let sut = makeSUT(session: ShowerAuthSession())
        XCTAssertFalse(sut.viewModel.uiState.isLoggedIn)
        XCTAssertFalse(sut.viewModel.canCopyAccountId)

        sut.auth.session.send(
            ShowerAuthSession(
                accessToken: "access-2",
                refreshToken: "refresh-2",
                subject: "new-subject-id",
                username: "ryan",
                name: ""
            )
        )
        let loggedIn = await showerWaitUntil {
            sut.viewModel.uiState.isLoggedIn
                && sut.viewModel.uiState.accountId == "new-subject-id"
                && sut.viewModel.uiState.accountLabel == "ryan"
                && sut.viewModel.canCopyAccountId
        }
        XCTAssertTrue(loggedIn)

        sut.auth.session.send(ShowerAuthSession())
        let loggedOut = await showerWaitUntil {
            !sut.viewModel.uiState.isLoggedIn
                && sut.viewModel.uiState.accountId == ""
                && !sut.viewModel.canCopyAccountId
        }
        XCTAssertTrue(loggedOut)
    }
}