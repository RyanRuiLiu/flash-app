import XCTest
@testable import Flash

final class XinghuoRepositoryTests: XCTestCase {
    private var suiteName = ""
    private var preferences: FlashPreferences!
    private var holder: XinghuoSessionHolder!
    private var local: XinghuoLocalDataSource!
    private var repository: XinghuoRepositoryImpl!

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
        suiteName = "XinghuoRepositoryTests-\(UUID().uuidString)"
        preferences = makeTestPreferences(suiteName)
        holder = XinghuoSessionHolder()
        local = XinghuoLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: XinghuoPassThroughCipher()
        )
        local.hydrate()
        repository = XinghuoRepositoryImpl(
            local: local,
            remote: makeXinghuoStubRemote(holder: holder),
            sessionHolder: holder
        )
    }

    override func tearDown() {
        UserDefaults(suiteName: suiteName)?.removePersistentDomain(forName: suiteName)
        StubURLProtocol.reset()
        super.tearDown()
    }

    func testLoginSuccessPersistsSessionAndRequestsApiPath() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"tk-1","account":"a1"}}
        """)
        try await repository.login(account: " a1 ", password: "pw")
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.url?.path, "/api/login")
        XCTAssertEqual(request.httpMethod, "POST")
        let body = try xinghuoRequestBody(request)
        XCTAssertEqual(body["account"] as? String, "a1")
        XCTAssertEqual(body["password"] as? String, "pw")
        XCTAssertEqual(holder.session.token, "tk-1")
        XCTAssertEqual(holder.session.account, "a1")
        XCTAssertEqual(repository.settings.session, XinghuoSession(token: "tk-1", account: "a1"))
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.account), "enc:a1")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.password), "enc:pw")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "enc:tk-1")
    }

    func testLoginBusinessFailureCarriesServerMessage() async {
        StubURLProtocol.enqueue("""
        {"code":1,"msg":"账号或密码错误","data":null}
        """)
        do {
            try await repository.login(account: "a1", password: "pw")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(xinghuoUserMessage(error), "账号或密码错误")
        }
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertNil(preferences.string(forKey: XinghuoPreferenceKeys.token))
    }

    func testLoginBlankTokenDoesNotPersist() async {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{}}
        """)
        do {
            try await repository.login(account: "a1", password: "pw")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(xinghuoUserMessage(error), "登录失败，请重试")
        }
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertNil(preferences.string(forKey: XinghuoPreferenceKeys.token))
    }

    func testLoginHttpFailureMapsNetworkMessage() async {
        StubURLProtocol.enqueue("{\"code\":-1,\"msg\":\"boom\"}", statusCode: 500)
        do {
            try await repository.login(account: "a1", password: "pw")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(xinghuoUserMessage(error), "网络异常，请稍后重试")
        }
        XCTAssertFalse(holder.session.isLoggedIn)
    }

    func testRefreshSessionTokenIgnoresCachedTokenAndPersistsNewLogin() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"tk-1"}}
        """)
        try await repository.login(account: "a1", password: "pw")
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"tk-2"}}
        """)

        let token = try await repository.refreshSessionToken()

        XCTAssertEqual(token, "tk-2")
        XCTAssertEqual(holder.session.token, "tk-2")
        XCTAssertEqual(StubURLProtocol.requestCount, 2)
        let refreshBody = try xinghuoRequestBody(StubURLProtocol.requests.last)
        XCTAssertEqual(refreshBody["account"] as? String, "a1")
        XCTAssertEqual(refreshBody["password"] as? String, "pw")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "enc:tk-2")
    }

    func testHttpUnauthorizedMapsToUnauthorizedEnvelopeMessage() async {
        StubURLProtocol.enqueue("""
        {"code":401,"msg":"会话已过期"}
        """, statusCode: 401)
        do {
            try await repository.login(account: "a1", password: "pw")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(xinghuoUserMessage(error), "会话已过期")
        }
        XCTAssertFalse(holder.session.isLoggedIn)
    }

    func testEnsureSessionTokenReturnsCurrentTokenWithoutRequest() async throws {
        holder.set(XinghuoSession(token: "tk-current", account: "a1"))
        let token = try await repository.ensureSessionToken()
        XCTAssertEqual(token, "tk-current")
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }

    func testEnsureSessionTokenWithoutCredentialsFails() async {
        holder.set(XinghuoSession())
        do {
            _ = try await repository.ensureSessionToken()
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(xinghuoUserMessage(error), "星火助手未登录")
        }
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }

    func testEnsureSessionTokenRelogsWithStoredCredentials() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"tk-1"}}
        """)
        try await repository.login(account: "a1", password: "pw")
        holder.set(XinghuoSession())
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"tk-2"}}
        """)
        let token = try await repository.ensureSessionToken()
        XCTAssertEqual(token, "tk-2")
        XCTAssertEqual(holder.session.token, "tk-2")
        XCTAssertEqual(StubURLProtocol.requestCount, 2)
        let retryBody = try xinghuoRequestBody(StubURLProtocol.requests.last)
        XCTAssertEqual(retryBody["account"] as? String, "a1")
        XCTAssertEqual(retryBody["password"] as? String, "pw")
    }

    func testLogoutClearsAuthAndKeepsEnabled() async throws {
        repository.setEnabled(true)
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"tk-1"}}
        """)
        try await repository.login(account: "a1", password: "pw")
        try repository.logout()
        XCTAssertFalse(holder.session.isLoggedIn)
        XCTAssertFalse(repository.settings.session.isLoggedIn)
        XCTAssertTrue(repository.settings.enabled)
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.account), "")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.password), "")
        XCTAssertEqual(preferences.string(forKey: XinghuoPreferenceKeys.token), "")
    }

    func testSetEnabledPersistsBeforeLogin() {
        repository.setEnabled(true)
        XCTAssertTrue(repository.settings.enabled)
        XCTAssertTrue(preferences.bool(forKey: XinghuoPreferenceKeys.enabled))
    }
}