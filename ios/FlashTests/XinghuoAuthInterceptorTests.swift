import XCTest
@testable import Flash

final class XinghuoAuthInterceptorTests: XCTestCase {
    private let url = URL(string: "https://xinghuo.test/api/login")!

    func testAuthorizeWithTokenSetsBearer() async {
        let holder = XinghuoSessionHolder()
        holder.markHydrated()
        holder.set(XinghuoSession(token: "tk-1"))
        let interceptor = XinghuoAuthInterceptor(sessionHolder: holder)
        let signed = await interceptor.authorize(URLRequest(url: url))
        XCTAssertEqual(signed.value(forHTTPHeaderField: "Authorization"), "Bearer tk-1")
    }

    func testAuthorizeWithoutTokenIsAnonymous() async {
        let holder = XinghuoSessionHolder()
        holder.markHydrated()
        holder.set(XinghuoSession())
        let interceptor = XinghuoAuthInterceptor(sessionHolder: holder)
        let signed = await interceptor.authorize(URLRequest(url: url))
        XCTAssertNil(signed.value(forHTTPHeaderField: "Authorization"))
    }

    func testAuthorizeTrimsToken() async {
        let holder = XinghuoSessionHolder()
        holder.markHydrated()
        holder.set(XinghuoSession(token: "  tk-2  "))
        let interceptor = XinghuoAuthInterceptor(sessionHolder: holder)
        let signed = await interceptor.authorize(URLRequest(url: url))
        XCTAssertEqual(signed.value(forHTTPHeaderField: "Authorization"), "Bearer tk-2")
    }

    func testHolderAwaitHydrationTimesOutThenPassesAfterMark() async {
        let holder = XinghuoSessionHolder()
        let timedOut = await holder.awaitHydration(timeoutMs: 20)
        XCTAssertFalse(timedOut)
        holder.markHydrated()
        let hydrated = await holder.awaitHydration(timeoutMs: 20)
        XCTAssertTrue(hydrated)
    }

    func testApiClientInjectsBearerHeaderOnRequest() async {
        StubURLProtocol.reset()
        defer { StubURLProtocol.reset() }
        let holder = XinghuoSessionHolder()
        holder.markHydrated()
        holder.set(XinghuoSession(token: "tk-1"))
        let remote = makeXinghuoStubRemote(holder: holder)
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"ok","data":{"list":[]}}
        """)
        let result = await remote.machineList()
        guard case .success = result else {
            XCTFail("expected success")
            return
        }
        let request = StubURLProtocol.requests.first
        XCTAssertEqual(request?.url?.path, "/api/machine/list")
        XCTAssertEqual(request?.httpMethod, "GET")
        XCTAssertEqual(request?.value(forHTTPHeaderField: "Authorization"), "Bearer tk-1")
    }
}