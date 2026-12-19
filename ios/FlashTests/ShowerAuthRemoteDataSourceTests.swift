import XCTest
@testable import Flash

/// 账号中心远端数据源回归测试：令牌交换、刷新、账号信息与撤销请求形状。
final class ShowerAuthRemoteDataSourceTests: XCTestCase {
    private var source: ShowerAuthRemoteDataSource!

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
        source = ShowerAuthRemoteDataSource(
            authBaseURL: URL(string: "https://auth.test/")!,
            apiBaseURL: URL(string: "https://api.test/")!,
            urlSession: StubURLProtocol.makeSession()
        )
    }

    override func tearDown() {
        StubURLProtocol.reset()
        source = nil
        super.tearDown()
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

    func testExchangeAuthorizationCode_postsRfc6749FormAndParsesToken() async throws {
        StubURLProtocol.enqueue(
            """
            {"access_token":"access-1","refresh_token":"refresh-1","token_type":"Bearer","expires_in":3600}
            """
        )
        let token = try await source.exchangeAuthorizationCode(code: "code-1", codeVerifier: "verifier-1")
        XCTAssertEqual(token.accessToken, "access-1")
        XCTAssertEqual(token.refreshToken, "refresh-1")

        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/login/oauth/access_token")
        XCTAssertEqual(
            request.value(forHTTPHeaderField: "Content-Type"),
            "application/x-www-form-urlencoded"
        )
        XCTAssertEqual(request.value(forHTTPHeaderField: "Accept"), "application/json")
        let body = try formBody(request)
        XCTAssertEqual(body["grant_type"], "authorization_code")
        XCTAssertEqual(body["client_id"], "8eff473bdb7b6de0d59f")
        XCTAssertEqual(body["code"], "code-1")
        XCTAssertEqual(body["code_verifier"], "verifier-1")
        XCTAssertEqual(body["redirect_uri"], "com.ryanliu.flash:/oauth2redirect")
        XCTAssertEqual(body["resource"], "https://ntu-shower.ryanliu.cn")
    }

    func testRefreshToken_postsRotateGrantToTokenEndpoint() async throws {
        StubURLProtocol.enqueue(
            #"{"access_token":"access-2","refresh_token":"refresh-2","token_type":"bearer"}"#
        )
        let token = try await source.refreshToken("refresh-1")
        XCTAssertEqual(token.accessToken, "access-2")
        XCTAssertEqual(token.refreshToken, "refresh-2")

        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/login/oauth/access_token")
        XCTAssertEqual(
            request.value(forHTTPHeaderField: "Content-Type"),
            "application/x-www-form-urlencoded"
        )
        XCTAssertEqual(request.value(forHTTPHeaderField: "Accept"), "application/json")
        let body = try formBody(request)
        XCTAssertEqual(body["grant_type"], "refresh_token")
        XCTAssertEqual(body["refresh_token"], "refresh-1")
        XCTAssertEqual(body["client_id"], "8eff473bdb7b6de0d59f")
        XCTAssertEqual(body["resource"], "https://ntu-shower.ryanliu.cn")
    }

    func testTokenError_returnsFailureWithServerDescription() async {
        StubURLProtocol.enqueue(
            #"{"error":"invalid_grant","error_description":"invalid code"}"#,
            statusCode: 400
        )
        do {
            _ = try await source.exchangeAuthorizationCode(code: "code-1", codeVerifier: "verifier-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(error as? ShowerBusinessError, ShowerBusinessError("invalid code"))
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "invalid code")
        }
    }

    func testTokenError_fallsBackToErrorFieldWhenDescriptionMissing() async {
        StubURLProtocol.enqueue(#"{"error":"invalid_grant"}"#, statusCode: 400)
        do {
            _ = try await source.refreshToken("refresh-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual(
                error as? ShowerOAuthFailure,
                ShowerOAuthFailure(code: "invalid_grant", message: "invalid_grant")
            )
        }
    }

    func testParseToken_rejectsNonBearerAndMissingFields() async {
        StubURLProtocol.enqueue(
            #"{"access_token":"a","refresh_token":"r","token_type":"MAC"}"#
        )
        do {
            _ = try await source.refreshToken("refresh-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "令牌响应 token_type 非 Bearer: MAC")
        }

        StubURLProtocol.enqueue(#"{"refresh_token":"r","token_type":"Bearer"}"#)
        do {
            _ = try await source.refreshToken("refresh-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "令牌响应缺少 access_token")
        }

        StubURLProtocol.enqueue(#"{"access_token":"a","token_type":"Bearer"}"#)
        do {
            _ = try await source.refreshToken("refresh-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "令牌响应缺少 refresh_token")
        }
    }

    func testFetchMe_usesBearerAndParsesDisplayName() async throws {
        StubURLProtocol.enqueue(
            """
            {
              "subject": "sub-1",
              "subject_type": "user",
              "username": "ryan",
              "name": "Ryan",
              "roles": [],
              "permissions": [],
              "device_scope": {"all_devices": true, "device_ids": []},
              "client_id": "8eff473bdb7b6de0d59f"
            }
            """
        )
        let me = try await source.fetchMe(accessToken: "access-1")
        XCTAssertEqual(me, ShowerMe(subject: "sub-1", username: "ryan", name: "Ryan"))
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "GET")
        XCTAssertEqual(request.url?.path, "/api/v1/auth/me")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Authorization"), "Bearer access-1")
    }

    func testFetchMe_blankNameFallsBackToUsername() async throws {
        StubURLProtocol.enqueue(#"{"subject":"sub-1","username":"ryan","name":""}"#)
        let me = try await source.fetchMe(accessToken: "access-1")
        XCTAssertEqual(me.name, "ryan")
        XCTAssertEqual(me.username, "ryan")
    }

    func testFetchMe_missingIdentityFieldsFail() async {
        StubURLProtocol.enqueue(#"{"subject":"","username":"ryan","name":"Ryan"}"#)
        do {
            _ = try await source.fetchMe(accessToken: "access-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "账号信息缺少 subject")
        }

        StubURLProtocol.enqueue(#"{"subject":"sub-1","username":"","name":"Ryan"}"#)
        do {
            _ = try await source.fetchMe(accessToken: "access-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "账号信息缺少 username")
        }
    }

    func testRevokeRefreshToken_postsRfc7009FormBody() async throws {
        StubURLProtocol.enqueue("", statusCode: 200)
        try await source.revokeRefreshToken("refresh-1")
        let request = try XCTUnwrap(StubURLProtocol.requests.first)
        XCTAssertEqual(request.httpMethod, "POST")
        XCTAssertEqual(request.url?.path, "/api/login/oauth/revoke")
        XCTAssertEqual(
            request.value(forHTTPHeaderField: "Content-Type"),
            "application/x-www-form-urlencoded"
        )
        XCTAssertEqual(request.value(forHTTPHeaderField: "Accept"), "application/json")
        let components = try XCTUnwrap(URLComponents(url: request.url!, resolvingAgainstBaseURL: false))
        XCTAssertTrue((components.queryItems ?? []).isEmpty)
        let body = try formBody(request)
        XCTAssertEqual(body["token"], "refresh-1")
        XCTAssertEqual(body["token_type_hint"], "refresh_token")
        XCTAssertEqual(body["client_id"], "8eff473bdb7b6de0d59f")
    }

    func testRevokeRefreshToken_httpFailureThrowsServerError() async {
        StubURLProtocol.enqueue(#"{"error":"invalid_token"}"#, statusCode: 400)
        do {
            try await source.revokeRefreshToken("refresh-1")
            XCTFail("expected failure")
        } catch {
            XCTAssertEqual((error as? ShowerBusinessError)?.message, "invalid_token")
        }
    }
}