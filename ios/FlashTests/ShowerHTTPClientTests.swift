import XCTest
@testable import Flash

/// 浴室 HTTP 客户端回归：Bearer 注入、匿名发出、401 单次刷新重试与水合门控。
final class ShowerHTTPClientTests: XCTestCase {
    private let url = URL(string: "https://api.test/api/v1/devices")!

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    private func makeRequest() -> URLRequest {
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        return request
    }

    private func makeClient(
        holder: ShowerAuthSessionHolder?,
        refresher: ShowerTokenRefresher? = nil,
        hydrationWaitMs: Int = 100
    ) -> ShowerHTTPClient {
        ShowerHTTPClient(
            sessionHolder: holder,
            tokenRefresher: refresher,
            urlSession: StubURLProtocol.makeSession(),
            hydrationWaitMs: hydrationWaitMs
        )
    }

    func testIntercept_withSession_setsBearer() async throws {
        let holder = ShowerAuthSessionHolder()
        holder.set(ShowerAuthSession(accessToken: "token-1", refreshToken: "refresh-1"))
        holder.markHydrated()
        StubURLProtocol.enqueue("{}")
        let (_, response) = try await makeClient(holder: holder).send(makeRequest())
        XCTAssertEqual(response.statusCode, 200)
        XCTAssertEqual(
            StubURLProtocol.requests.first?.value(forHTTPHeaderField: "Authorization"),
            "Bearer token-1"
        )
    }

    func testIntercept_withoutSession_isAnonymous() async throws {
        let holder = ShowerAuthSessionHolder()
        holder.set(ShowerAuthSession())
        holder.markHydrated()
        StubURLProtocol.enqueue("{}")
        _ = try await makeClient(holder: holder).send(makeRequest())
        XCTAssertNil(StubURLProtocol.requests.first?.value(forHTTPHeaderField: "Authorization"))
    }

    func testIntercept_hydrationTimeout_sendsWithInMemorySession() async throws {
        let holder = ShowerAuthSessionHolder()
        holder.set(ShowerAuthSession(accessToken: "memory-token", refreshToken: "refresh-1"))
        StubURLProtocol.enqueue("{}")
        _ = try await makeClient(holder: holder, hydrationWaitMs: 20).send(makeRequest())
        XCTAssertEqual(
            StubURLProtocol.requests.first?.value(forHTTPHeaderField: "Authorization"),
            "Bearer memory-token"
        )
        XCTAssertFalse(holder.isHydrated())
    }

    func testUnauthorized_retriesOnceWithRefreshedToken() async throws {
        let holder = ShowerAuthSessionHolder()
        holder.set(ShowerAuthSession(accessToken: "old-token", refreshToken: "refresh-1"))
        holder.markHydrated()
        let refresher = ShowerStubTokenRefresher(
            result: ShowerAuthSession(accessToken: "new-token", refreshToken: "refresh-2")
        )
        StubURLProtocol.enqueue("", statusCode: 401)
        StubURLProtocol.enqueue("{}", statusCode: 200)

        let (_, response) = try await makeClient(holder: holder, refresher: refresher).send(makeRequest())
        XCTAssertEqual(response.statusCode, 200)
        XCTAssertEqual(refresher.failedTokens, ["old-token"])
        XCTAssertEqual(StubURLProtocol.requestCount, 2)
        XCTAssertEqual(
            StubURLProtocol.requests[0].value(forHTTPHeaderField: "Authorization"),
            "Bearer old-token"
        )
        XCTAssertEqual(
            StubURLProtocol.requests[1].value(forHTTPHeaderField: "Authorization"),
            "Bearer new-token"
        )
    }

    func testRefreshFailure_returnsUnauthorizedWithoutRetry() async throws {
        let holder = ShowerAuthSessionHolder()
        holder.set(ShowerAuthSession(accessToken: "old-token", refreshToken: "refresh-1"))
        holder.markHydrated()
        let refresher = ShowerStubTokenRefresher(result: nil)
        StubURLProtocol.enqueue("", statusCode: 401)

        let (_, response) = try await makeClient(holder: holder, refresher: refresher).send(makeRequest())
        XCTAssertEqual(response.statusCode, 401)
        XCTAssertEqual(refresher.failedTokens, ["old-token"])
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
    }

    func testAnonymousUnauthorized_doesNotRefresh() async throws {
        let refresher = ShowerStubTokenRefresher(
            result: ShowerAuthSession(accessToken: "new-token", refreshToken: "refresh-2")
        )
        StubURLProtocol.enqueue("", statusCode: 401)
        let (_, response) = try await makeClient(holder: nil, refresher: refresher).send(makeRequest())
        XCTAssertEqual(response.statusCode, 401)
        XCTAssertTrue(refresher.failedTokens.isEmpty)
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
    }

    func testRetriedRequestStillUnauthorized_doesNotRefreshAgain() async throws {
        let holder = ShowerAuthSessionHolder()
        holder.set(ShowerAuthSession(accessToken: "old-token", refreshToken: "refresh-1"))
        holder.markHydrated()
        let refresher = ShowerStubTokenRefresher(
            result: ShowerAuthSession(accessToken: "new-token", refreshToken: "refresh-2")
        )
        StubURLProtocol.enqueue("", statusCode: 401)
        StubURLProtocol.enqueue("", statusCode: 401)

        let (_, response) = try await makeClient(holder: holder, refresher: refresher).send(makeRequest())
        XCTAssertEqual(response.statusCode, 401)
        XCTAssertEqual(refresher.failedTokens, ["old-token"])
        XCTAssertEqual(StubURLProtocol.requestCount, 2)
    }
}