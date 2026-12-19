import XCTest
@testable import Flash

/// 截取模式 token 提供者回归测试：NQT/IMEI 绑定形态选取、目标机未绑定或绑定形态
/// 不可用时 IMEI 自动绑定、缺 IMEI 失败、401 自动重登。
final class XinghuoWasherPayTokenProviderTests: XCTestCase {
    private var provider: XinghuoWasherPayTokenProvider!
    private var fakeRepository: FakeXinghuoRepository!
    private var holder: XinghuoSessionHolder!

    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
        fakeRepository = FakeXinghuoRepository()
        holder = XinghuoSessionHolder()
        holder.markHydrated()
        provider = XinghuoWasherPayTokenProvider(
            repository: fakeRepository,
            remote: makeXinghuoStubRemote(holder: holder)
        )
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    func testAcquireNqtBoundEntryReturnsSessionToken() async throws {
        StubURLProtocol.enqueue(machineListNqtJson)
        StubURLProtocol.enqueue(selectJson)

        let result = await acquire(goodsId: Self.goodsId5, imei: Self.imei5)

        XCTAssertEqual(try result.get(), "session-token")
        XCTAssertEqual(StubURLProtocol.requests.count, 2)
        XCTAssertEqual(StubURLProtocol.requests.first?.url?.path, "/api/machine/list")
        XCTAssertEqual(StubURLProtocol.requests.first?.httpMethod, "GET")
        XCTAssertEqual(StubURLProtocol.requests.last?.url?.path, "/api/machine/select")
        let selectBody = try xinghuoRequestBody(StubURLProtocol.requests.last)
        XCTAssertEqual(selectBody["id"] as? Int, 297)
    }

    func testAcquireImeiBoundEntryReturnsSessionToken() async throws {
        StubURLProtocol.enqueue(machineListImeiJson)
        StubURLProtocol.enqueue(selectJson)

        let result = await acquire(goodsId: Self.goodsId1, imei: nil)

        XCTAssertEqual(try result.get(), "session-token")
    }

    func testAcquireSessionExpiredRelogsOnceAndRetries() async throws {
        StubURLProtocol.enqueue(machineListNqtJson)
        StubURLProtocol.enqueue("""
        {"code":401,"msg":"登录已失效"}
        """)
        StubURLProtocol.enqueue(selectJson)

        let result = await acquire(goodsId: Self.goodsId5, imei: Self.imei5)

        XCTAssertEqual(try result.get(), "session-token")
        XCTAssertEqual(fakeRepository.reloginCalls, 1)
        XCTAssertEqual(StubURLProtocol.requests.count, 3)
        XCTAssertEqual(StubURLProtocol.requests[1].url?.path, "/api/machine/select")
        XCTAssertEqual(StubURLProtocol.requests[2].url?.path, "/api/machine/select")
    }

    func testAcquireSessionExpiredRealRepositoryRelogsAndRetriesWithNewToken() async throws {
        let suite = "XinghuoPayTokenProviderRealRepo-\(UUID().uuidString)"
        defer { UserDefaults(suiteName: suite)?.removePersistentDomain(forName: suite) }
        let preferences = makeTestPreferences(suite)
        let local = XinghuoLocalDataSource(
            preferences: preferences,
            sessionHolder: holder,
            secretCipher: XinghuoPassThroughCipher()
        )
        local.hydrate()
        try local.saveLogin(
            session: XinghuoSession(token: "old-token", account: "a1"),
            password: "pw"
        )
        let repository = XinghuoRepositoryImpl(
            local: local,
            remote: makeXinghuoStubRemote(holder: holder),
            sessionHolder: holder
        )
        let realProvider = XinghuoWasherPayTokenProvider(
            repository: repository,
            remote: makeXinghuoStubRemote(holder: holder)
        )
        StubURLProtocol.reset()
        StubURLProtocol.enqueue(machineListNqtJson)
        StubURLProtocol.enqueue("""
        {"code":401,"msg":"登录已失效"}
        """)
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{"token":"new-token"}}
        """)
        StubURLProtocol.enqueue(selectJson)

        let prepared = await realProvider.prepareTokenSource(
            goodsId: Self.goodsId5,
            imei: Self.imei5,
            orgId: Self.orgId,
            deviceName: Self.deviceName
        )
        let source = try prepared.get()
        let result = await source.acquireToken()

        XCTAssertEqual(try result.get(), "session-token")
        XCTAssertEqual(holder.session.token, "new-token")
        XCTAssertEqual(StubURLProtocol.requestCount, 4)
        XCTAssertEqual(StubURLProtocol.requests[2].url?.path, "/api/login")
        XCTAssertEqual(
            StubURLProtocol.requests[3].value(forHTTPHeaderField: "Authorization"),
            "Bearer new-token"
        )
    }

    func testAcquireUnboundTargetAutoBindsWithImeiAndSelects() async throws {
        StubURLProtocol.enqueue(machineListWithoutTargetJson)
        StubURLProtocol.enqueue(bindJson)
        StubURLProtocol.enqueue(selectJson)

        let result = await acquire(goodsId: Self.goodsId7, imei: Self.imei7)

        XCTAssertEqual(try result.get(), "session-token")
        XCTAssertEqual(StubURLProtocol.requests.count, 3)
        let listRequest = StubURLProtocol.requests[0]
        let bindRequest = StubURLProtocol.requests[1]
        let selectRequest = StubURLProtocol.requests[2]
        XCTAssertEqual(listRequest.url?.path, "/api/machine/list")
        XCTAssertEqual(bindRequest.url?.path, "/api/machine/bind")
        XCTAssertEqual(selectRequest.url?.path, "/api/machine/select")
        let bindBody = try xinghuoRequestBody(bindRequest)
        XCTAssertEqual(bindBody["machine_id"] as? String, Self.goodsId7)
        XCTAssertEqual(bindBody["code_type"] as? String, "IMEI")
        XCTAssertEqual(bindBody["code_value"] as? String, Self.imei7)
        XCTAssertEqual(bindBody["shop_id"] as? String, Self.orgId)
        XCTAssertEqual(bindBody["name"] as? String, Self.deviceName)
        XCTAssertEqual(bindBody["category"] as? String, "洗衣机")
    }

    func testAcquireUnboundTargetWithoutDeviceNameUsesFallbackName() async throws {
        StubURLProtocol.enqueue(machineListWithoutTargetJson)
        StubURLProtocol.enqueue(bindJson)
        StubURLProtocol.enqueue(selectJson)
        let prepared = await provider.prepareTokenSource(
            goodsId: Self.goodsId7,
            imei: Self.imei7,
            orgId: Self.orgId,
            deviceName: nil
        )
        let source = try prepared.get()
        _ = await source.acquireToken()

        let bindBody = try xinghuoRequestBody(StubURLProtocol.requests[1])
        XCTAssertEqual(bindBody["name"] as? String, "洗衣机9508")
    }

    func testAcquireCodelessBindingAutoBindsToUpdate() async throws {
        StubURLProtocol.enqueue(machineListCodelessJson)
        StubURLProtocol.enqueue(bindJson)
        StubURLProtocol.enqueue(selectJson)

        let result = await acquire(goodsId: Self.goodsId7, imei: Self.imei7)

        XCTAssertEqual(try result.get(), "session-token")
        XCTAssertEqual(StubURLProtocol.requests.count, 3)
        XCTAssertEqual(StubURLProtocol.requests[1].url?.path, "/api/machine/bind")
    }

    func testAcquireUnboundTargetWithoutImeiFailsAfterList() async {
        StubURLProtocol.enqueue(machineListWithoutTargetJson)

        let result = await acquire(goodsId: Self.goodsId7, imei: nil)

        XCTAssertEqual(failureMessage(result), "设备信息缺少 IMEI，无法自动绑定星火助手")
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
    }

    func testAcquireBlankSessionTokenFailsWithRetryMessage() async {
        StubURLProtocol.enqueue(machineListNqtJson)
        StubURLProtocol.enqueue(selectJsonWithBlankToken)

        let result = await acquire(goodsId: Self.goodsId5, imei: Self.imei5)

        XCTAssertEqual(failureMessage(result), "获取洗衣会话失败，请重试")
        // 清单+选择 2 次请求，不重试。
        XCTAssertEqual(StubURLProtocol.requestCount, 2)
    }

    func testAcquireTransportFailureMapsNetworkMessage() async {
        StubURLProtocol.enqueue("{\"code\":-1,\"msg\":\"boom\"}", statusCode: 500)

        let result = await acquire(goodsId: Self.goodsId5, imei: Self.imei5)

        XCTAssertEqual(failureMessage(result), "网络异常，请稍后重试")
    }

    func testPreparedSourceReusesResolvedEntryAcrossAcquires() async throws {
        StubURLProtocol.enqueue(machineListNqtJson)
        StubURLProtocol.enqueue(selectJson)
        StubURLProtocol.enqueue(selectJson)

        let prepared = await provider.prepareTokenSource(
            goodsId: Self.goodsId5,
            imei: Self.imei5,
            orgId: Self.orgId,
            deviceName: Self.deviceName
        )
        let source = try prepared.get()
        let first = await source.acquireToken()
        let second = await source.acquireToken()

        XCTAssertEqual(try first.get(), "session-token")
        XCTAssertEqual(try second.get(), "session-token")
        XCTAssertEqual(StubURLProtocol.requestCount, 3)
        XCTAssertEqual(StubURLProtocol.requests[0].url?.path, "/api/machine/list")
        XCTAssertEqual(StubURLProtocol.requests[1].url?.path, "/api/machine/select")
        XCTAssertEqual(StubURLProtocol.requests[2].url?.path, "/api/machine/select")
    }

    func testInterceptionEnabledFollowsRepositorySettings() {
        fakeRepository.settings.enabled = true
        XCTAssertTrue(provider.isInterceptionEnabled())
        fakeRepository.settings.enabled = false
        XCTAssertFalse(provider.isInterceptionEnabled())
    }

    private func acquire(goodsId: String, imei: String?) async -> Result<String, Error> {
        let prepared = await provider.prepareTokenSource(
            goodsId: goodsId,
            imei: imei,
            orgId: Self.orgId,
            deviceName: Self.deviceName
        )
        switch prepared {
        case .success(let source):
            return await source.acquireToken()
        case .failure(let error):
            return .failure(error)
        }
    }

    private func failureMessage(_ result: Result<String, Error>) -> String? {
        guard case .failure(let error) = result else {
            XCTFail("expected failure")
            return nil
        }
        return xinghuoUserMessage(error)
    }

    private var machineListNqtJson: String {
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":297,"machine_id":"\(Self.goodsId5)","shop_id":"\(Self.orgId)",
            "code_type":"NQT","code_value":"uuid-5"}
        ]}}
        """
    }

    private var machineListImeiJson: String {
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":442,"machine_id":"\(Self.goodsId1)","shop_id":"\(Self.orgId)",
            "code_type":"IMEI","code_value":"\(Self.imei1)"}
        ]}}
        """
    }

    private var machineListWithoutTargetJson: String {
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":297,"machine_id":"\(Self.goodsId5)","shop_id":"\(Self.orgId)",
            "code_type":"NQT","code_value":"uuid-5"}
        ]}}
        """
    }

    private var machineListCodelessJson: String {
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":418,"machine_id":"\(Self.goodsId7)","shop_id":"\(Self.orgId)",
            "code_type":"","code_value":"\(Self.goodsId7)"}
        ]}}
        """
    }

    private var selectJsonWithBlankToken: String {
        """
        {"code":0,"msg":"ok","data":{"machine_id":"\(Self.goodsId5)","shop_id":"\(Self.orgId)",
        "token":"","qr_upload_id":0}}
        """
    }

    private var bindJson: String {
        """
        {"code":0,"msg":"绑定成功","data":{"id":453}}
        """
    }

    private var selectJson: String {
        """
        {"code":0,"msg":"ok","data":{"machine_id":"\(Self.goodsId5)","shop_id":"\(Self.orgId)",
        "token":"session-token","qr_upload_id":0}}
        """
    }

    private static let goodsId1 = "1101169502"
    private static let goodsId5 = "1101169506"
    private static let goodsId7 = "1101169508"
    private static let imei1 = "862270067234860"
    private static let imei5 = "862270069481261"
    private static let imei7 = "862270068738075"
    private static let orgId = "200103230"
    private static let deviceName = "洗衣机7号机"
}

/// 契约假仓库：开关开启、重登即发新 token，记录调用次数。
private final class FakeXinghuoRepository: XinghuoRepository {
    var reloginCalls = 0
    var settings = XinghuoSettingsState(enabled: true)

    func setEnabled(_ enabled: Bool) {}

    func login(account: String, password: String) async throws {
        reloginCalls += 1
    }

    func logout() throws {}

    func ensureSessionToken() async throws -> String {
        try await login(account: "account", password: "password")
        return "fresh-token"
    }

    func refreshSessionToken() async throws -> String {
        try await login(account: "account", password: "password")
        return "fresh-token"
    }
}