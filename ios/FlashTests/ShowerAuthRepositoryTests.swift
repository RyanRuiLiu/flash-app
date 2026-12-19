import XCTest
@testable import Flash

/// 账号认证仓库回归测试：PKCE 授权地址、回跳交换、刷新轮换、退出登录与单飞刷新。
final class ShowerAuthRepositoryTests: XCTestCase {
    private struct SUT {
        let repository: ShowerAuthRepositoryImpl
        let local: ShowerAuthLocalDataSource
        let inbox: ShowerMessageInbox
    }

    private func makeSUT() -> SUT {
        let preferences = makeTestPreferences("ShowerAuthRepoTests.\(UUID().uuidString)")
        let holder = ShowerAuthSessionHolder()
        let local = ShowerAuthLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        let remote = ShowerAuthRemoteDataSource(
            authBaseURL: URL(string: "https://auth.test/")!,
            apiBaseURL: URL(string: "https://api.test/")!,
            urlSession: StubURLProtocol.makeSession()
        )
        let repository = ShowerAuthRepositoryImpl(localDataSource: local, remoteDataSource: remote)
        let inbox = ShowerMessageInbox()
        inbox.observe(repository.messages)
        return SUT(repository: repository, local: local, inbox: inbox)
    }

    private func queryItems(_ urlString: String) -> [String: String] {
        guard let url = URL(string: urlString),
              let components = URLComponents(url: url, resolvingAgainstBaseURL: false) else {
            return [:]
        }
        var result: [String: String] = [:]
        for item in components.queryItems ?? [] {
            result[item.name] = item.value ?? ""
        }
        return result
    }

    private func formBody(_ request: URLRequest) throws -> [String: String] {
        let encoded = String(decoding: request.httpBody ?? Data(), as: UTF8.self)
        let components = try XCTUnwrap(URLComponents(string: "https://example.invalid/?\(encoded)"))
        var result: [String: String] = [:]
        for item in components.queryItems ?? [] {
            result[item.name] = item.value ?? ""
        }
        return result
    }

    private func callbackURL(query: String) -> URL {
        URL(
            string: "com.ryanliu.flash:/oauth2redirect?\(query)&iss=https%3A%2F%2Fauth.ryanliu.cn"
        )!
    }

    func testBeginAuthorization_buildsPkceAuthorizationUrl() throws {
        let sut = makeSUT()
        let result = sut.repository.beginAuthorization()
        let urlString = try result.get()
        let url = try XCTUnwrap(URL(string: urlString))
        let components = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
        XCTAssertEqual(components.host, "auth.ryanliu.cn")
        XCTAssertEqual(components.path, "/login/oauth/authorize")
        let query = queryItems(urlString)
        XCTAssertEqual(query["response_type"], "code")
        XCTAssertEqual(query["client_id"], "8eff473bdb7b6de0d59f")
        XCTAssertEqual(query["redirect_uri"], "com.ryanliu.flash:/oauth2redirect")
        XCTAssertEqual(query["scope"], "openid profile")
        XCTAssertEqual(query["resource"], "https://ntu-shower.ryanliu.cn")
        XCTAssertEqual(query["code_challenge_method"], "S256")
        XCTAssertNil(query["client_secret"])
        XCTAssertFalse((query["state"] ?? "").isEmpty)
        XCTAssertFalse((query["code_challenge"] ?? "").isEmpty)
    }

    @MainActor
    func testAuthorizationRedirect_exchangesCodeAndPersistsSession() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        let authorizationUrl = try sut.repository.beginAuthorization().get()
        let query = queryItems(authorizationUrl)
        let state = query["state"] ?? ""
        let challenge = query["code_challenge"] ?? ""
        StubURLProtocol.enqueue(
            #"{"access_token":"access-1","refresh_token":"refresh-1","token_type":"Bearer"}"#
        )
        StubURLProtocol.enqueue(
            """
            {
              "subject": "sub-1",
              "username": "ryan",
              "name": "Ryan",
              "roles": [],
              "permissions": [],
              "device_scope": {"all_devices": true, "device_ids": []}
            }
            """
        )

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "code=code-1&state=\(state)")
        )

        let done = await showerWaitUntil {
            sut.repository.session.value.isLoggedIn && sut.inbox.count >= 1
        }
        XCTAssertTrue(done)
        let session = sut.repository.session.value
        XCTAssertEqual(session.accessToken, "access-1")
        XCTAssertEqual(session.refreshToken, "refresh-1")
        XCTAssertEqual(session.subject, "sub-1")
        XCTAssertEqual(session.username, "ryan")
        XCTAssertEqual(session.name, "Ryan")
        XCTAssertEqual(sut.inbox.messages, ["登录成功"])

        XCTAssertEqual(StubURLProtocol.requestCount, 2)
        let tokenRequest = StubURLProtocol.requests[0]
        XCTAssertEqual(tokenRequest.url?.path, "/api/login/oauth/access_token")
        let verifier = try formBody(tokenRequest)["code_verifier"] ?? ""
        XCTAssertEqual(ShowerPkce.challenge(verifier), challenge)
        let meRequest = StubURLProtocol.requests[1]
        XCTAssertEqual(meRequest.url?.path, "/api/v1/auth/me")
        XCTAssertEqual(meRequest.value(forHTTPHeaderField: "Authorization"), "Bearer access-1")
    }

    @MainActor
    func testAuthorizationRedirect_stateMismatch_rejectedWithoutNetwork() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        _ = try sut.repository.beginAuthorization().get()

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "code=code-1&state=wrong-state")
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录请求已失效，请重新登录"])
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
    }

    @MainActor
    func testAuthorizationRedirect_issuerMismatch_rejectedWithoutNetwork() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        let state = queryItems(try sut.repository.beginAuthorization().get())["state"] ?? ""

        sut.repository.handleAuthorizationRedirect(
            url: URL(
                string: "com.ryanliu.flash:/oauth2redirect?code=code-1&state=\(state)&iss=https%3A%2F%2Fevil.example"
            )!
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录失败，请重试"])
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
    }

    @MainActor
    func testAuthorizationRedirect_missingStateOrCode_rejectedAsExpired() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        _ = try sut.repository.beginAuthorization().get()

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "state=anything")
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录请求已失效，请重新登录"])
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }

    @MainActor
    func testAuthorizationRedirect_error_emitsFailureMessage() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        _ = try sut.repository.beginAuthorization().get()

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "error=access_denied")
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录失败，请重试"])
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }

    @MainActor
    func testAuthorizationRedirect_ignoresUnknownOrLegacyRedirect() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        _ = try sut.repository.beginAuthorization().get()

        sut.repository.handleAuthorizationRedirect(
            url: URL(string: "https://oauth2redirect?code=code-1&state=x")!
        )
        sut.repository.handleAuthorizationRedirect(
            url: URL(
                string: "com.ryanliu.flash://oauth2redirect?code=code-1&state=x&iss=https%3A%2F%2Fauth.ryanliu.cn"
            )!
        )
        sut.repository.handleAuthorizationRedirect(
            url: URL(
                string: "com.ryanliu.flash:/other/path?code=code-1&state=x&iss=https%3A%2F%2Fauth.ryanliu.cn"
            )!
        )
        try? await Task.sleep(nanoseconds: 30_000_000)

        XCTAssertTrue(sut.inbox.messages.isEmpty)
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
    }

    @MainActor
    func testAuthorizationRedirect_exchangeFailure_emitsLoginFailed() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        let state = queryItems(try sut.repository.beginAuthorization().get())["state"] ?? ""
        StubURLProtocol.enqueue(
            #"{"error":"invalid_grant","error_description":"invalid code"}"#,
            statusCode: 400
        )

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "code=code-1&state=\(state)")
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录失败，请重试"])
        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
    }

    @MainActor
    func testAuthorizationRedirect_profileFetchFailure_revokesTokenAndEmitsLoginFailed() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        let state = queryItems(try sut.repository.beginAuthorization().get())["state"] ?? ""
        StubURLProtocol.enqueue(
            #"{"access_token":"access-1","refresh_token":"refresh-1","token_type":"Bearer"}"#
        )
        StubURLProtocol.enqueue(#"{"subject":"","username":"ryan"}"#)
        StubURLProtocol.enqueue("", statusCode: 200)

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "code=code-1&state=\(state)")
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录失败，请重试"])
        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
        XCTAssertEqual(StubURLProtocol.requestCount, 3)
        let revokeRequest = StubURLProtocol.requests[2]
        XCTAssertEqual(revokeRequest.url?.path, "/api/login/oauth/revoke")
        let components = try XCTUnwrap(URLComponents(url: revokeRequest.url!, resolvingAgainstBaseURL: false))
        XCTAssertTrue((components.queryItems ?? []).isEmpty)
        let revokeBody = try formBody(revokeRequest)
        XCTAssertEqual(revokeBody["token"], "refresh-1")
        XCTAssertEqual(revokeBody["token_type_hint"], "refresh_token")
    }

    func testRefreshSession_rotatesTokensAndKeepsProfile() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "old-access",
                refreshToken: "old-refresh",
                subject: "sub-1",
                username: "ryan",
                name: "Ryan"
            )
        )
        StubURLProtocol.enqueue(
            #"{"access_token":"new-access","refresh_token":"new-refresh","token_type":"Bearer"}"#
        )

        let refreshed = await sut.repository.refreshSession(failedAccessToken: "old-access")

        XCTAssertEqual(refreshed?.accessToken, "new-access")
        XCTAssertEqual(refreshed?.refreshToken, "new-refresh")
        XCTAssertEqual(refreshed?.subject, "sub-1")
        XCTAssertEqual(refreshed?.username, "ryan")
        XCTAssertEqual(refreshed?.name, "Ryan")
        XCTAssertEqual(sut.repository.session.value.accessToken, "new-access")
        XCTAssertEqual(sut.repository.session.value.refreshToken, "new-refresh")
        XCTAssertEqual(sut.repository.session.value.name, "Ryan")
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
        let request = StubURLProtocol.requests[0]
        XCTAssertEqual(request.url?.path, "/api/login/oauth/access_token")
        let requestBody = try formBody(request)
        XCTAssertEqual(requestBody["grant_type"], "refresh_token")
        XCTAssertEqual(requestBody["refresh_token"], "old-refresh")
    }

    func testRefreshSession_staleFailedToken_returnsCurrentWithoutNetwork() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "newer-access",
                refreshToken: "newer-refresh",
                username: "ryan",
                name: "Ryan"
            )
        )

        let refreshed = await sut.repository.refreshSession(failedAccessToken: "older-access")

        XCTAssertEqual(refreshed?.accessToken, "newer-access")
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }

    func testRefreshSession_failureClearsSessionAndEmitsExpiredMessage() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "old-access",
                refreshToken: "old-refresh",
                subject: "sub-1",
                username: "ryan",
                name: "Ryan"
            )
        )
        StubURLProtocol.enqueue(
            #"{"error":"invalid_grant","error_description":"refresh token expired"}"#,
            statusCode: 400
        )

        let refreshed = await sut.repository.refreshSession(failedAccessToken: "old-access")

        XCTAssertNil(refreshed)
        XCTAssertEqual(sut.inbox.messages, ["登录已失效，请重新登录"])
        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
        XCTAssertFalse(sut.local.session.value.isLoggedIn)
    }

    func testRefreshSession_transportFailureKeepsSessionWithoutExpiredMessage() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "old-access",
                refreshToken: "old-refresh",
                subject: "sub-1",
                username: "ryan",
                name: "Ryan"
            )
        )
        StubURLProtocol.enqueue("", statusCode: 500)

        let refreshed = await sut.repository.refreshSession(failedAccessToken: "old-access")

        XCTAssertNil(refreshed)
        XCTAssertTrue(sut.inbox.messages.isEmpty)
        XCTAssertTrue(sut.repository.session.value.isLoggedIn)
        XCTAssertEqual(sut.repository.session.value.accessToken, "old-access")
        XCTAssertTrue(sut.local.session.value.isLoggedIn)
    }

    func testRefreshSession_nonInvalidGrantOAuthErrorKeepsSession() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "old-access",
                refreshToken: "old-refresh",
                subject: "sub-1",
                username: "ryan",
                name: "Ryan"
            )
        )
        StubURLProtocol.enqueue(
            #"{"error":"invalid_client","error_description":"client rejected"}"#,
            statusCode: 400
        )

        let refreshed = await sut.repository.refreshSession(failedAccessToken: "old-access")

        XCTAssertNil(refreshed)
        XCTAssertTrue(sut.inbox.messages.isEmpty)
        XCTAssertTrue(sut.repository.session.value.isLoggedIn)
        XCTAssertEqual(sut.repository.session.value.accessToken, "old-access")
    }

    func testRefreshSession_loggedOut_returnsNilWithoutNetwork() async {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()

        let refreshed = await sut.repository.refreshSession(failedAccessToken: "old-access")

        XCTAssertNil(refreshed)
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }

    func testRefreshSession_concurrentCalls_rotateOnce() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "old-access",
                refreshToken: "old-refresh",
                username: "ryan",
                name: "Ryan"
            )
        )
        StubURLProtocol.enqueue(
            #"{"access_token":"new-access","refresh_token":"new-refresh","token_type":"Bearer"}"#
        )

        async let first = sut.repository.refreshSession(failedAccessToken: "old-access")
        async let second = sut.repository.refreshSession(failedAccessToken: "old-access")
        let firstResult = await first
        let secondResult = await second

        XCTAssertEqual(firstResult?.accessToken, "new-access")
        XCTAssertEqual(secondResult?.accessToken, "new-access")
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
    }

    @MainActor
    func testLogout_clearsLocalSessionAndRevokesRefreshToken() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        try sut.local.saveSession(
            ShowerAuthSession(
                accessToken: "access-1",
                refreshToken: "refresh-1",
                username: "ryan",
                name: "Ryan"
            )
        )
        StubURLProtocol.enqueue("", statusCode: 200)

        try await sut.repository.logout()

        XCTAssertFalse(sut.repository.session.value.isLoggedIn)
        XCTAssertFalse(sut.local.session.value.isLoggedIn)
        let revoked = await showerWaitUntil {
            StubURLProtocol.requests.contains { $0.url?.path == "/api/login/oauth/revoke" }
        }
        XCTAssertTrue(revoked)
        let request = try XCTUnwrap(
            StubURLProtocol.requests.first { $0.url?.path == "/api/login/oauth/revoke" }
        )
        let components = try XCTUnwrap(URLComponents(url: request.url!, resolvingAgainstBaseURL: false))
        XCTAssertTrue((components.queryItems ?? []).isEmpty)
        let body = try formBody(request)
        XCTAssertEqual(body["token"], "refresh-1")
        XCTAssertEqual(body["token_type_hint"], "refresh_token")
        XCTAssertEqual(body["client_id"], "8eff473bdb7b6de0d59f")
    }

    @MainActor
    func testLogout_clearsPendingAuthorization() async throws {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let sut = makeSUT()
        let state = queryItems(try sut.repository.beginAuthorization().get())["state"] ?? ""
        try await sut.repository.logout()

        sut.repository.handleAuthorizationRedirect(
            url: callbackURL(query: "code=code-1&state=\(state)")
        )

        let done = await showerWaitUntil { sut.inbox.count >= 1 }
        XCTAssertTrue(done)
        XCTAssertEqual(sut.inbox.messages, ["登录请求已失效，请重新登录"])
        XCTAssertEqual(StubURLProtocol.requestCount, 0)
    }
}