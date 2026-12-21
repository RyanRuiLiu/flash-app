import Combine
import Foundation
import XCTest
@testable import Flash

/// 透传测试密文：加前缀以便断言确实走过加密存储路径，解密要求前缀匹配。
final class ShowerTestPassThroughCipher: FlashSecretCipher {
    enum CipherError: Error {
        case invalidCiphertext
    }

    private static let prefix = "pt:"
    private(set) var encryptCalls = 0
    private(set) var decryptCalls = 0

    func encrypt(_ plaintext: String) throws -> String {
        encryptCalls += 1
        return Self.prefix + plaintext
    }

    func decrypt(_ ciphertext: String) throws -> String {
        decryptCalls += 1
        guard ciphertext.hasPrefix(Self.prefix) else {
            throw CipherError.invalidCiphertext
        }
        return String(ciphertext.dropFirst(Self.prefix.count))
    }
}

/// 收集字符串发布流（PassthroughSubject / AnyPublisher）。
final class ShowerMessageInbox {
    private let lock = NSLock()
    private var storage: [String] = []
    private var cancellables: [AnyCancellable] = []

    func observe<P: Publisher>(_ publisher: P) where P.Output == String, P.Failure == Never {
        let cancellable = publisher.sink { [weak self] message in
            guard let self else { return }
            self.lock.lock()
            self.storage.append(message)
            self.lock.unlock()
        }
        lock.lock()
        cancellables.append(cancellable)
        lock.unlock()
    }

    var messages: [String] {
        lock.lock()
        defer { lock.unlock() }
        return storage
    }

    var count: Int {
        lock.lock()
        defer { lock.unlock() }
        return storage.count
    }

    func reset() {
        lock.lock()
        storage.removeAll()
        lock.unlock()
    }
}

/// 异步门控：测试持门时阻塞替身调用，放行后恢复。
final class ShowerTestGate {
    private let lock = NSLock()
    private var opened = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func wait() async {
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            lock.lock()
            if opened {
                lock.unlock()
                continuation.resume()
            } else {
                waiters.append(continuation)
                lock.unlock()
            }
        }
    }

    func open() {
        lock.lock()
        opened = true
        let pending = waiters
        waiters.removeAll()
        lock.unlock()
        pending.forEach { $0.resume() }
    }
}

/// 主线程异步轮询等待条件成立；超时返回 false。
@MainActor
@discardableResult
func showerWaitUntil(
    timeout: TimeInterval = 3,
    intervalNanoseconds: UInt64 = 10_000_000,
    _ condition: @escaping @MainActor () async -> Bool
) async -> Bool {
    let deadline = Date().addingTimeInterval(timeout)
    while Date() < deadline {
        if await condition() { return true }
        try? await Task.sleep(nanoseconds: intervalNanoseconds)
    }
    return await condition()
}

/// 浴室仓库替身：全量可编程结果与门控。
final class ShowerFakeRepository: ShowerRepository {
    let credentials = CurrentValueSubject<ShowerCredentials, Never>(ShowerCredentials())
    let liveState = CurrentValueSubject<ShowerLiveState, Never>(ShowerLiveState())
    let holdState = CurrentValueSubject<ShowerHoldState, Never>(.none)

    var saveResult: Result<Void, Error> = .success(())
    var assignResult: Result<String, Error> = .success("")
    var settleResult: Result<String, Error> = .success("")
    var releaseResult: Result<String, Error> = .success("")
    var waterOpenResult: Result<Void, Error> = .success(())
    var waterCloseResult: Result<Void, Error> = .success(())
    var waterDoorStatusesResult: Result<[Int: Int], Error> = .success([:])
    var refreshHoldResult: Result<ShowerHoldState, Error> = .success(ShowerHoldState.none)
    var setHoldResult: Result<ShowerHoldState, Error> = .success(ShowerHoldState.pending)
    var resumePowerResult: Result<ShowerResumeOutcome, Error> = .success(.resumed)
    var reconcileResult: Result<Void, Error> = .success(())
    var bootstrapResult: Result<Void, Error> = .success(())
    var beginLiveBootstrapHandler: (() -> ShowerBootstrapWaiter)?

    var saveGate: ShowerTestGate?
    var assignGate: ShowerTestGate?
    var settleGate: ShowerTestGate?
    var releaseGate: ShowerTestGate?
    var waterOpenGate: ShowerTestGate?
    var waterCloseGate: ShowerTestGate?
    var waterDoorStatusesGate: ShowerTestGate?
    var refreshHoldGate: ShowerTestGate?
    var setHoldGate: ShowerTestGate?
    var resumePowerGate: ShowerTestGate?
    var reconcileGate: ShowerTestGate?

    private(set) var saveCalls: [ShowerCredentials] = []
    private(set) var assignCalls: [(doorId: Int, pair: ShowerCredentialPair)] = []
    private(set) var settleCalls: [ShowerCredentialPair] = []
    private(set) var releaseCalls: [Int] = []
    private(set) var waterOpenCalls: [Int] = []
    private(set) var waterCloseCalls: [Int] = []
    private(set) var waterDoorStatusesCalls = 0
    private(set) var holdCalls: [String] = []
    private(set) var foregroundCalls: [Bool] = []
    private(set) var networkChangedCalls = 0
    private(set) var bootstrapCallCount = 0
    private(set) var reconcileCallCount = 0
    private(set) var registeredEnsureHandler: (() -> Void)?

    func saveCredentials(_ credentials: ShowerCredentials) async throws {
        saveCalls.append(credentials)
        if let saveGate { await saveGate.wait() }
        switch saveResult {
        case .success:
            self.credentials.send(credentials)
        case .failure(let error):
            throw error
        }
    }

    func assignDoor(doorId: Int, pair: ShowerCredentialPair) async throws -> String {
        if let assignGate { await assignGate.wait() }
        assignCalls.append((doorId: doorId, pair: pair))
        return try assignResult.get()
    }

    func settleDoor(pair: ShowerCredentialPair) async throws -> String {
        if let settleGate { await settleGate.wait() }
        settleCalls.append(pair)
        return try settleResult.get()
    }

    func releaseDoor(doorNo: Int) async throws -> String {
        if let releaseGate { await releaseGate.wait() }
        releaseCalls.append(doorNo)
        return try releaseResult.get()
    }

    func waterOpen(doorNo: Int) async throws {
        if let waterOpenGate { await waterOpenGate.wait() }
        waterOpenCalls.append(doorNo)
        try waterOpenResult.get()
    }

    func waterClose(doorNo: Int) async throws {
        if let waterCloseGate { await waterCloseGate.wait() }
        waterCloseCalls.append(doorNo)
        try waterCloseResult.get()
    }

    func waterDoorStatuses() async throws -> [Int: Int] {
        waterDoorStatusesCalls += 1
        if let waterDoorStatusesGate { await waterDoorStatusesGate.wait() }
        return try waterDoorStatusesResult.get()
    }

    func refreshHoldStatus() async throws -> ShowerHoldState {
        holdCalls.append("refreshHold")
        if let refreshHoldGate { await refreshHoldGate.wait() }
        let state = try refreshHoldResult.get()
        holdState.send(state)
        return state
    }

    func setHold() async throws -> ShowerHoldState {
        holdCalls.append("setHold")
        if let setHoldGate { await setHoldGate.wait() }
        let state = try setHoldResult.get()
        holdState.send(state)
        return state
    }

    func resumePower() async throws -> ShowerResumeOutcome {
        holdCalls.append("resumePower")
        if let resumePowerGate { await resumePowerGate.wait() }
        let outcome = try resumePowerResult.get()
        holdState.send(.none)
        return outcome
    }

    func setAppForeground(_ foreground: Bool) {
        foregroundCalls.append(foreground)
    }

    func onDefaultNetworkChanged() {
        networkChangedCalls += 1
    }

    func beginLiveBootstrap() -> ShowerBootstrapWaiter {
        bootstrapCallCount += 1
        if let beginLiveBootstrapHandler {
            return beginLiveBootstrapHandler()
        }
        let waiter = ShowerBootstrapWaiter()
        waiter.complete(bootstrapResult)
        return waiter
    }

    func awaitLiveBootstrap(_ waiter: ShowerBootstrapWaiter) async -> Result<Void, Error> {
        await waiter.wait()
    }

    func reconcileLiveState() async -> Result<Void, Error> {
        reconcileCallCount += 1
        if let reconcileGate { await reconcileGate.wait() }
        return reconcileResult
    }

    func setLiveSessionEnsureHandler(_ handler: @escaping () -> Void) {
        registeredEnsureHandler = handler
    }

    func beginLiveRefresh() {
        updateLiveState { state in
            state.isLiveRefreshInFlight = true
            state.liveRefreshFailed = false
        }
    }

    func endLiveRefresh() {
        updateLiveState { state in
            state.isLiveRefreshInFlight = false
        }
    }

    func updateLiveState(_ transform: (inout ShowerLiveState) -> Void) {
        var next = liveState.value
        transform(&next)
        liveState.send(next)
    }

    func setLiveSocketConnected(_ value: Bool) {
        updateLiveState { $0.isSocketConnected = value }
    }

    func setDeviceOnline(_ value: Bool) {
        updateLiveState { $0.deviceOnline = value }
    }

    func setDoors(_ value: [ShowerDoor]) {
        updateLiveState { $0.doors = value }
    }

    func setClockSkewSeconds(_ value: Double) {
        updateLiveState { $0.clockSkewSeconds = value }
    }

    func setHasCompletedLiveRefresh(_ value: Bool) {
        updateLiveState { $0.hasCompletedLiveRefresh = value }
    }

    func setIsLiveRefreshInFlight(_ value: Bool) {
        updateLiveState { $0.isLiveRefreshInFlight = value }
    }

    func setLiveRefreshFailed(_ value: Bool) {
        updateLiveState { $0.liveRefreshFailed = value }
    }

    func triggerRegisteredEnsureHandler() {
        registeredEnsureHandler?()
    }
}

/// 认证仓库替身。
final class ShowerFakeAuthRepository: ShowerAuthRepository {
    let session: CurrentValueSubject<ShowerAuthSession, Never>
    let messages = PassthroughSubject<String, Never>()

    var beginAuthorizationResult: Result<String, Error> = .success("https://auth.ryanliu.cn/login/oauth/authorize")
    var logoutError: Error?
    var logoutGate: ShowerTestGate?
    var refreshResult: ShowerAuthSession?

    private(set) var beginAuthorizationCallCount = 0
    private(set) var logoutCallCount = 0
    private(set) var redirectUrls: [URL] = []
    private(set) var refreshFailedTokens: [String] = []

    init(session: ShowerAuthSession = ShowerAuthSession(
        accessToken: "token",
        refreshToken: "refresh",
        username: "ryan",
        name: "Ryan"
    )) {
        self.session = CurrentValueSubject(session)
    }

    func beginAuthorization() -> Result<String, Error> {
        beginAuthorizationCallCount += 1
        return beginAuthorizationResult
    }

    func handleAuthorizationRedirect(url: URL) {
        redirectUrls.append(url)
    }

    func logout() async throws {
        logoutCallCount += 1
        if let logoutGate { await logoutGate.wait() }
        if let logoutError { throw logoutError }
    }

    func refreshSession(failedAccessToken: String) async -> ShowerAuthSession? {
        refreshFailedTokens.append(failedAccessToken)
        return refreshResult
    }
}

/// 401 刷新器替身。
final class ShowerStubTokenRefresher: ShowerTokenRefresher {
    var result: ShowerAuthSession?
    var gate: ShowerTestGate?
    private(set) var failedTokens: [String] = []

    init(result: ShowerAuthSession? = nil) {
        self.result = result
    }

    func refreshSession(failedAccessToken: String) async -> ShowerAuthSession? {
        failedTokens.append(failedAccessToken)
        if let gate { await gate.wait() }
        return result
    }
}

/// 真实仓库组合（HTTP 走 URLProtocol 桩，WSS 不建立连接）。
final class ShowerRepositoryHarness {
    let preferences: FlashPreferences
    let credentialsHolder: ShowerCredentialsHolder
    let localDataSource: ShowerLocalDataSource
    let liveStateStore: ShowerLiveStateStore
    let sessionHolder: ShowerAuthSessionHolder
    let remoteDataSource: ShowerRemoteDataSource
    let liveDataSource: ShowerLiveDataSource
    let repository: ShowerRepositoryImpl

    init(
        baseURL: URL = URL(string: "https://ntu-shower.test/")!,
        tokenRefresher: ShowerTokenRefresher? = nil,
        bootstrapTimeoutMs: Int = 50
    ) {
        let preferences = makeTestPreferences("ShowerTests.\(UUID().uuidString)")
        let credentialsHolder = ShowerCredentialsHolder()
        let localDataSource = ShowerLocalDataSource(
            preferences: preferences,
            credentialsHolder: credentialsHolder,
            secretCipher: ShowerTestPassThroughCipher()
        )
        let liveStateStore = ShowerLiveStateStore()
        let sessionHolder = ShowerAuthSessionHolder()
        sessionHolder.markHydrated()
        let remoteDataSource = ShowerRemoteDataSource(
            baseURL: baseURL,
            sessionHolder: sessionHolder,
            tokenRefresher: tokenRefresher,
            urlSession: StubURLProtocol.makeSession(),
            hydrationWaitMs: 100
        )
        let urlSessionConfiguration = URLSessionConfiguration.ephemeral
        urlSessionConfiguration.protocolClasses = [StubURLProtocol.self]
        let liveDataSource = ShowerLiveDataSource(
            stateStore: liveStateStore,
            remoteDataSource: remoteDataSource,
            sessionHolder: sessionHolder,
            wssURL: URL(string: "wss://ntu-shower.test/api/v1/stream")!,
            bootstrapTimeoutMs: bootstrapTimeoutMs,
            reconnectBackoffInitialMs: 10,
            reconnectBackoffMaxMs: 20,
            pingIntervalSeconds: 60,
            urlSessionConfiguration: urlSessionConfiguration
        )
        let repository = ShowerRepositoryImpl(
            localDataSource: localDataSource,
            liveStateStore: liveStateStore,
            remoteDataSource: remoteDataSource,
            liveDataSource: liveDataSource
        )
        self.preferences = preferences
        self.credentialsHolder = credentialsHolder
        self.localDataSource = localDataSource
        self.liveStateStore = liveStateStore
        self.sessionHolder = sessionHolder
        self.remoteDataSource = remoteDataSource
        self.liveDataSource = liveDataSource
        self.repository = repository
    }

    func signIn(_ accessToken: String = "test-token", refreshToken: String = "test-refresh") {
        sessionHolder.set(ShowerAuthSession(accessToken: accessToken, refreshToken: refreshToken))
        sessionHolder.markHydrated()
    }
}