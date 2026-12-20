import Combine
import Foundation

/// 浴室 WSS 实时会话。
///
/// - 策略开关与前后台共同决定是否保持连接。
/// - 意外断线：刷新失败标记置位，指数退避静默重连。
/// - 连接建立后补取 `/api/v1/devices` 与 `/api/v1/doors` 全量快照；通道仅推送增量。
/// - 不向连接发送任何文本或二进制帧，仅按固定间隔发送协议层 ping。
/// - 引导生命周期（建连、超时、退避重连与 waiter 完成）由本类独占；任一终态 waiter 恰好完成一次。
final class ShowerLiveDataSource {
    private let logger = FlashLogger(name: "ShowerLiveDataSource")
    private let stateStore: ShowerLiveStateStore
    private let remoteDataSource: ShowerRemoteDataSource
    private let sessionHolder: ShowerAuthSessionHolder
    private let wssURL: URL
    private let bootstrapTimeoutMs: Int
    private let reconnectBackoffInitialMs: Int
    private let reconnectBackoffMaxMs: Int
    private let pingIntervalSeconds: TimeInterval
    private let urlSessionConfiguration: URLSessionConfiguration

    private let lock = NSRecursiveLock()
    private var policyShouldConnect = false
    private var appForeground = true
    private var generation = 0
    private var socketTask: URLSessionWebSocketTask?
    private var socketSession: URLSession?
    private var snapshotWaiter: ShowerBootstrapWaiter?
    private var reconnectTask: Task<Void, Never>?
    private var bootstrapDeadlineTask: Task<Void, Never>?
    private var pingTask: Task<Void, Never>?
    private var receiveTask: Task<Void, Never>?
    private var backoffMs: Int
    private var sessionEnsureHandler: (() -> Void)?

    private var deviceVersion: Int64 = 0
    private var doorsVersion: Int64 = 0
    private var deviceOnline = false
    private var doors: [ShowerDoor] = []
    private var clockSkewSeconds = 0.0
    private var hasCompletedLiveRefresh = false
    private var reconcileInFlight = false

    init(
        stateStore: ShowerLiveStateStore,
        remoteDataSource: ShowerRemoteDataSource,
        sessionHolder: ShowerAuthSessionHolder,
        wssURL: URL = ShowerApiConfig.wssURL,
        bootstrapTimeoutMs: Int = ShowerApiConfig.bootstrapTimeoutMs,
        reconnectBackoffInitialMs: Int = ShowerApiConfig.reconnectBackoffInitialMs,
        reconnectBackoffMaxMs: Int = ShowerApiConfig.reconnectBackoffMaxMs,
        pingIntervalSeconds: TimeInterval = ShowerApiConfig.wssPingIntervalSeconds,
        urlSessionConfiguration: URLSessionConfiguration? = nil
    ) {
        self.stateStore = stateStore
        self.remoteDataSource = remoteDataSource
        self.sessionHolder = sessionHolder
        self.wssURL = wssURL
        self.bootstrapTimeoutMs = bootstrapTimeoutMs
        self.reconnectBackoffInitialMs = reconnectBackoffInitialMs
        self.reconnectBackoffMaxMs = reconnectBackoffMaxMs
        self.pingIntervalSeconds = pingIntervalSeconds
        self.backoffMs = reconnectBackoffInitialMs
        if let urlSessionConfiguration {
            self.urlSessionConfiguration = urlSessionConfiguration
        } else {
            let configuration = URLSessionConfiguration.default
            configuration.timeoutIntervalForRequest = TimeInterval(ShowerApiConfig.bootstrapTimeoutSeconds)
            self.urlSessionConfiguration = configuration
        }
    }

    // MARK: - 会话控制

    /// 注册会话 Ensure 回调（刷新协调器：互斥 + inFlight）。
    func setSessionEnsureHandler(_ handler: @escaping () -> Void) {
        lock.lock()
        sessionEnsureHandler = handler
        lock.unlock()
    }

    private func ensureHandlerSnapshot() -> (() -> Void)? {
        lock.lock()
        defer { lock.unlock() }
        return sessionEnsureHandler
    }

    /// 策略层是否应连接。
    func setPolicyShouldConnect(_ connected: Bool) {
        lock.lock()
        policyShouldConnect = connected
        lock.unlock()
        if !connected {
            cancelReconnect()
            closeCurrent(clearLiveSnapshot: true)
            OperationTrace.event(
                logger: logger,
                action: "shower-wss-disconnect",
                category: "network",
                outcome: nil,
                message: "wss disconnected by policy"
            )
        }
    }

    /// 有效应连接：策略允许且 App 在前台。
    func shouldStayConnected() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return policyShouldConnect && appForeground
    }

    /// App 前后台切换。
    func setAppForeground(_ foreground: Bool) {
        lock.lock()
        let wasForeground = appForeground
        appForeground = foreground
        lock.unlock()
        if !foreground && wasForeground {
            pauseForBackground()
        } else if foreground && !wasForeground {
            cancelReconnect()
            lock.lock()
            backoffMs = reconnectBackoffInitialMs
            lock.unlock()
            ensureHandlerSnapshot()?()
        }
    }

    /// 强制断线再连。
    func beginForceReconnect() -> ShowerBootstrapWaiter {
        let waiter = ShowerBootstrapWaiter()
        if !shouldStayConnected() {
            closeCurrent(clearLiveSnapshot: true)
            let error = ShowerBusinessError("不应连接")
            stateStore.update { current in
                var next = current
                next.liveRefreshFailed = true
                return next
            }
            waiter.complete(.failure(error))
            return waiter
        }
        cancelReconnect()
        lock.lock()
        backoffMs = reconnectBackoffInitialMs
        lock.unlock()
        closeCurrent(clearLiveSnapshot: false)
        lock.lock()
        snapshotWaiter = waiter
        lock.unlock()
        openSocket()
        return waiter
    }

    /// 默认网络变更：旧 TCP 会话作废，重置退避并经协调器收敛重建。
    func onDefaultNetworkChanged() {
        if !shouldStayConnected() {
            return
        }
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-reconnect",
            category: "network",
            outcome: nil,
            message: "wss reconnect requested by default network change"
        )
        cancelReconnect()
        lock.lock()
        backoffMs = reconnectBackoffInitialMs
        lock.unlock()
        closeCurrent(clearLiveSnapshot: false)
        ensureHandlerSnapshot()?()
    }

    private func pauseForBackground() {
        cancelReconnect()
        lock.lock()
        generation += 1
        let task = socketTask
        socketTask = nil
        let session = socketSession
        socketSession = nil
        let deadline = bootstrapDeadlineTask
        bootstrapDeadlineTask = nil
        let ping = pingTask
        pingTask = nil
        let receive = receiveTask
        receiveTask = nil
        let waiter = snapshotWaiter
        snapshotWaiter = nil
        publishLiveStateLocked(
            isSocketConnected: false,
            liveRefreshFailed: waiter != nil ? true : nil
        )
        lock.unlock()
        deadline?.cancel()
        ping?.cancel()
        receive?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        session?.invalidateAndCancel()
        waiter?.complete(.failure(ShowerBusinessError("已进入后台")))
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-disconnect",
            category: "network",
            outcome: nil,
            message: "wss paused while app in background"
        )
    }

    // MARK: - 连接生命周期

    private func openSocket() {
        guard shouldStayConnected() else {
            failUnconnectedBootstrap(error: ShowerBusinessError("不应连接"))
            return
        }
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-connect",
            category: "network",
            outcome: nil,
            message: "wss connecting"
        )
        lock.lock()
        generation += 1
        let gen = generation
        lock.unlock()
        publishTransportConnecting()
        var request = URLRequest(url: wssURL)
        if let token = sessionHolder.session.accessToken.trimmedNonBlank {
            request.setValue(
                ShowerApiConfig.authBearerPrefix + token,
                forHTTPHeaderField: ShowerApiConfig.headerAuthorization
            )
        }
        let delegate = ShowerWebSocketDelegate()
        delegate.onOpen = { [weak self] task, session in
            self?.handleSocketOpen(gen: gen, task: task, session: session)
        }
        delegate.onClosed = { [weak self] in
            self?.handleSocketClosed(gen: gen)
        }
        delegate.onFailure = { [weak self] error in
            self?.handleSocketFailure(gen: gen, error: error)
        }
        let session = URLSession(
            configuration: urlSessionConfiguration,
            delegate: delegate,
            delegateQueue: nil
        )
        let task = session.webSocketTask(with: request)
        lock.lock()
        if gen != generation {
            lock.unlock()
            task.cancel(with: .goingAway, reason: nil)
            session.invalidateAndCancel()
            return
        }
        let previousTask = socketTask
        let previousSession = socketSession
        let previousPing = pingTask
        let previousReceive = receiveTask
        socketTask = task
        socketSession = session
        pingTask = nil
        receiveTask = nil
        lock.unlock()
        previousPing?.cancel()
        previousReceive?.cancel()
        previousTask?.cancel(with: .goingAway, reason: nil)
        previousSession?.invalidateAndCancel()
        task.resume()
        armBootstrapDeadline(gen: gen)
    }

    private func handleSocketOpen(gen: Int, task: URLSessionWebSocketTask, session: URLSession) {
        lock.lock()
        let current = generation
        lock.unlock()
        guard gen == current else {
            task.cancel(with: .normalClosure, reason: nil)
            return
        }
        // 不向该连接发送任何文本或二进制帧：服务端据此探测断连。
        publishSocketOpenAwaitingLiveBootstrap()
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-connect",
            category: "network",
            outcome: "success",
            message: "wss connected"
        )
        startReceiveLoop(gen: gen, task: task)
        startPingLoop(gen: gen, task: task)
        refreshInitialState(gen: gen)
    }

    private func handleSocketClosed(gen: Int) {
        onSocketGone(gen: gen)
    }

    private func handleSocketFailure(gen: Int, error: Error) {
        lock.lock()
        let active = gen == generation && socketTask != nil
        lock.unlock()
        guard active else { return }
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-connect",
            category: "network",
            outcome: "failure",
            message: "wss failure: \(OperationTrace.describe(error))"
        )
        onSocketGone(gen: gen, error: error)
    }

    private func onSocketGone(gen: Int, error: Error? = nil) {
        lock.lock()
        guard gen == generation, socketTask != nil else {
            lock.unlock()
            return
        }
        let task = socketTask
        socketTask = nil
        let session = socketSession
        socketSession = nil
        let ping = pingTask
        pingTask = nil
        let receive = receiveTask
        receiveTask = nil
        let stayConnected = policyShouldConnect && appForeground
        lock.unlock()
        ping?.cancel()
        receive?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        session?.invalidateAndCancel()
        guard stayConnected else { return }
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-disconnect",
            category: "network",
            outcome: nil,
            message: "wss connection lost"
        )
        _ = terminateBootstrapFailure(
            error: error ?? URLError(.networkConnectionLost),
            expectedGen: gen,
            requireIncomplete: false
        )
    }

    private func startReceiveLoop(gen: Int, task: URLSessionWebSocketTask) {
        let loop = Task { [weak self] in
            while !Task.isCancelled {
                let message: URLSessionWebSocketTask.Message
                do {
                    message = try await task.receive()
                } catch {
                    if !Task.isCancelled {
                        self?.handleSocketFailure(gen: gen, error: error)
                    }
                    return
                }
                guard let self else { return }
                self.lock.lock()
                let current = self.generation
                self.lock.unlock()
                guard gen == current else { return }
                switch message {
                case .string(let text):
                    self.handleMessage(text, gen: gen)
                case .data:
                    break
                @unknown default:
                    break
                }
            }
        }
        lock.lock()
        if gen == generation {
            receiveTask = loop
        } else {
            loop.cancel()
        }
        lock.unlock()
    }

    private func startPingLoop(gen: Int, task: URLSessionWebSocketTask) {
        let interval = pingIntervalSeconds
        let loop = Task { [weak self] in
            while !Task.isCancelled {
                do {
                    try await Task.sleep(nanoseconds: UInt64(max(interval, 0) * 1_000_000_000))
                } catch {
                    return
                }
                if Task.isCancelled { return }
                do {
                    try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                        task.sendPing { error in
                            if let error {
                                continuation.resume(throwing: error)
                            } else {
                                continuation.resume()
                            }
                        }
                    }
                } catch {
                    if !Task.isCancelled {
                        self?.handleSocketFailure(gen: gen, error: error)
                    }
                    return
                }
            }
        }
        lock.lock()
        if gen == generation {
            pingTask = loop
        } else {
            loop.cancel()
        }
        lock.unlock()
    }

    private func armBootstrapDeadline(gen: Int) {
        cancelBootstrapDeadline()
        let timeoutMs = bootstrapTimeoutMs
        let deadline = Task { [weak self] in
            do {
                try await Task.sleep(nanoseconds: UInt64(max(timeoutMs, 0)) * 1_000_000)
            } catch {
                return
            }
            guard let self else { return }
            if Task.isCancelled { return }
            _ = self.terminateBootstrapFailure(
                error: ShowerTimeoutError(),
                expectedGen: gen,
                requireIncomplete: true,
                timeout: true
            )
        }
        lock.lock()
        if gen == generation {
            bootstrapDeadlineTask = deadline
        } else {
            deadline.cancel()
        }
        lock.unlock()
    }

    private func cancelBootstrapDeadline() {
        lock.lock()
        let task = bootstrapDeadlineTask
        bootstrapDeadlineTask = nil
        lock.unlock()
        task?.cancel()
    }

    private func bumpBackoffAndScheduleSilentReconnect() {
        lock.lock()
        let delayMs = backoffMs
        backoffMs = min(delayMs * 2, reconnectBackoffMaxMs)
        lock.unlock()
        scheduleSilentReconnectAfter(delayMs: delayMs)
    }

    private func scheduleSilentReconnectAfter(delayMs: Int) {
        lock.lock()
        let eligible = policyShouldConnect && appForeground && socketTask == nil
        lock.unlock()
        guard eligible else { return }
        cancelReconnect()
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-reconnect",
            category: "network",
            outcome: nil,
            message: "wss reconnect scheduled after \(delayMs) ms"
        )
        let reconnect = Task { [weak self] in
            do {
                try await Task.sleep(nanoseconds: UInt64(max(delayMs, 0)) * 1_000_000)
            } catch {
                return
            }
            guard let self else { return }
            if Task.isCancelled { return }
            self.lock.lock()
            let canOpen = self.policyShouldConnect && self.appForeground && self.socketTask == nil
            self.lock.unlock()
            if canOpen {
                self.openSocket()
            }
        }
        lock.lock()
        if policyShouldConnect && appForeground && socketTask == nil {
            reconnectTask?.cancel()
            reconnectTask = reconnect
        } else {
            reconnect.cancel()
        }
        lock.unlock()
    }

    private func cancelReconnect() {
        lock.lock()
        let task = reconnectTask
        reconnectTask = nil
        lock.unlock()
        task?.cancel()
    }

    // MARK: - 全量快照

    private func shouldRunInitialState(gen: Int) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return gen == generation && policyShouldConnect && appForeground && !hasCompletedLiveRefresh
    }

    private func refreshInitialState(gen: Int) {
        Task { [weak self] in
            guard let self else { return }
            try? await OperationTrace.run(
                logger: self.logger,
                action: "shower-initial-state",
                category: "network",
                freshTrace: true
            ) {
                if !self.shouldRunInitialState(gen: gen) {
                    OperationTrace.outcome(self.logger, "unknown", "shower initial state skipped")
                    return
                }
                self.lock.lock()
                let deviceVersionAtStart = self.deviceVersion
                let doorsVersionAtStart = self.doorsVersion
                self.lock.unlock()
                async let devicesAttempt = Self.attempt {
                    try await self.remoteDataSource.getJson(path: ShowerApiConfig.pathDevices)
                }
                async let doorsAttempt = Self.attempt {
                    try await self.remoteDataSource.getJson(path: ShowerApiConfig.pathDoors)
                }
                let (devicesResult, doorsResult) = await (devicesAttempt, doorsAttempt)
                if !self.shouldRunInitialState(gen: gen) {
                    OperationTrace.outcome(self.logger, "unknown", "shower initial state skipped")
                    return
                }
                let online = (try? devicesResult.get()).flatMap { raw in
                    ShowerLiveMapping.parseDeviceOnline(raw, deviceId: ShowerApiConfig.deviceId)
                }
                let fetchedDoors = (try? doorsResult.get()).map { raw in
                    ShowerLiveMapping.parseDoorsResponse(raw)
                }
                if online == nil && fetchedDoors == nil {
                    let error = URLError(.badServerResponse)
                    OperationTrace.failure(self.logger, error, "shower initial state unavailable")
                    _ = self.terminateBootstrapFailure(
                        error: error,
                        expectedGen: gen,
                        requireIncomplete: true
                    )
                    return
                }
                _ = self.applySnapshot(
                    online: online,
                    fetchedDoors: fetchedDoors,
                    deviceVersionAtStart: deviceVersionAtStart,
                    doorsVersionAtStart: doorsVersionAtStart
                )
                self.finalizeLiveBootstrapAndReleaseSnapshotWaiters(expectedGen: gen)
                self.lock.lock()
                let onlineNow = self.deviceOnline
                let doorCount = self.doors.count
                self.lock.unlock()
                OperationTrace.success(self.logger, "shower initial state loaded online=\(onlineNow) doors=\(doorCount)")
            }
        }
    }

    private static func attempt(_ operation: @escaping () async throws -> String) async -> Result<String, Error> {
        do {
            return .success(try await operation())
        } catch {
            return .failure(error)
        }
    }

    /// 权威快照核对：拉取设备在线标志与喷头列表，按推送版本栅栏合并。
    func reconcileSnapshot() async -> Result<Void, Error> {
        lock.lock()
        let allowed = policyShouldConnect
            && appForeground
            && hasCompletedLiveRefresh
            && !reconcileInFlight
        if allowed {
            reconcileInFlight = true
        }
        lock.unlock()
        guard allowed else {
            return .success(())
        }
        defer {
            lock.lock()
            reconcileInFlight = false
            lock.unlock()
        }
        return await reconcileOnce()
    }

    private func reconcileOnce() async -> Result<Void, Error> {
        do {
            return try await OperationTrace.run(
                logger: logger,
                action: "shower-snapshot-reconcile",
                category: "network"
            ) {
                lock.lock()
                let gen = generation
                let deviceVersionAtStart = deviceVersion
                let doorsVersionAtStart = doorsVersion
                lock.unlock()
                async let devicesAttempt = Self.attempt {
                    try await self.remoteDataSource.getJson(path: ShowerApiConfig.pathDevices)
                }
                async let doorsAttempt = Self.attempt {
                    try await self.remoteDataSource.getJson(path: ShowerApiConfig.pathDoors)
                }
                let (devicesResult, doorsResult) = await (devicesAttempt, doorsAttempt)
                let online = (try? devicesResult.get()).flatMap { raw in
                    ShowerLiveMapping.parseDeviceOnline(raw, deviceId: ShowerApiConfig.deviceId)
                }
                let fetchedDoors = (try? doorsResult.get()).map { raw in
                    ShowerLiveMapping.parseDoorsResponse(raw)
                }
                if online == nil && fetchedDoors == nil {
                    OperationTrace.failure(self.logger, nil, "shower snapshot unavailable")
                    return .failure(URLError(.badServerResponse))
                }
                self.lock.lock()
                let stillValid = gen == self.generation
                    && self.policyShouldConnect
                    && self.appForeground
                    && self.hasCompletedLiveRefresh
                let connected = self.socketTask != nil
                self.lock.unlock()
                if !stillValid {
                    OperationTrace.success(self.logger, "shower snapshot discarded after session change")
                    return .success(())
                }
                let applied = self.applySnapshot(
                    online: online,
                    fetchedDoors: fetchedDoors,
                    deviceVersionAtStart: deviceVersionAtStart,
                    doorsVersionAtStart: doorsVersionAtStart
                )
                if applied {
                    self.publishState(isSocketConnected: connected)
                }
                self.lock.lock()
                let onlineNow = self.deviceOnline
                let doorCount = self.doors.count
                self.lock.unlock()
                OperationTrace.success(self.logger, "shower snapshot reconciled online=\(onlineNow) doors=\(doorCount) applied=\(applied)")
                return .success(())
            }
        } catch {
            return .failure(error)
        }
    }

    private func applySnapshot(
        online: Bool?,
        fetchedDoors: [ShowerDoor]?,
        deviceVersionAtStart: Int64,
        doorsVersionAtStart: Int64
    ) -> Bool {
        var applied = false
        lock.lock()
        if let online, deviceVersion == deviceVersionAtStart {
            deviceOnline = online
            applied = true
        }
        if let fetchedDoors, doorsVersion == doorsVersionAtStart {
            doors = fetchedDoors
            applied = true
        }
        lock.unlock()
        return applied
    }

    /// 设备恢复在线且喷头列表为空时补一次快照核对。
    private func requestSnapshotReconcile() {
        lock.lock()
        let allowed = hasCompletedLiveRefresh && policyShouldConnect && appForeground
        lock.unlock()
        guard allowed else { return }
        Task { [weak self] in
            _ = await self?.reconcileSnapshot()
        }
    }

    // MARK: - 增量消息

    /// 处理一条 WSS 文本消息（解析失败仅记录日志）。
    func handleMessage(_ text: String, gen: Int? = nil) {
        guard let message = ShowerLiveMapping.parseObject(text) else {
            OperationTrace.event(
                logger: logger,
                action: "shower-wss-parse",
                category: "network",
                outcome: "failure",
                message: "wss message parse failed"
            )
            return
        }
        lock.lock()
        let messageGeneration = gen ?? generation
        lock.unlock()
        let clientNowSeconds = Date().timeIntervalSince1970
        if let skew = ShowerLiveMapping.calibrateClockSkew(message, clientNowSeconds: clientNowSeconds) {
            lock.lock()
            clockSkewSeconds = skew
            lock.unlock()
        }
        switch ShowerLiveMapping.messageType(message) {
        case ShowerLiveMapping.typeDoorUpdate:
            guard let parsed = ShowerLiveMapping.parseDoorUpdate(message) else {
                OperationTrace.event(
                    logger: logger,
                    action: "shower-wss-parse",
                    category: "network",
                    outcome: "failure",
                    message: "wss door.update missing doors payload, ignored"
                )
                return
            }
            lock.lock()
            doors = parsed
            doorsVersion += 1
            let completed = hasCompletedLiveRefresh
            lock.unlock()
            if !completed {
                finalizeLiveBootstrapAndReleaseSnapshotWaiters(expectedGen: messageGeneration)
            } else {
                publishState(isSocketConnected: true)
            }
        case ShowerLiveMapping.typeDeviceUpdate:
            let online = ShowerLiveMapping.parseDeviceUpdateOnline(message)
            var shouldReconcile = false
            if let online {
                lock.lock()
                let recovered = !deviceOnline && online
                deviceOnline = online
                deviceVersion += 1
                if !online {
                    doors = []
                    doorsVersion += 1
                }
                shouldReconcile = recovered && doors.isEmpty
                lock.unlock()
            }
            publishState(isSocketConnected: true)
            if shouldReconcile {
                requestSnapshotReconcile()
            }
        default:
            break
        }
    }

    private func finalizeLiveBootstrapAndReleaseSnapshotWaiters(expectedGen: Int? = nil) {
        lock.lock()
        if let expectedGen, expectedGen != generation {
            lock.unlock()
            return
        }
        if hasCompletedLiveRefresh {
            lock.unlock()
            return
        }
        hasCompletedLiveRefresh = true
        let waiter = snapshotWaiter
        snapshotWaiter = nil
        publishLiveStateLocked(isSocketConnected: true, liveRefreshFailed: false)
        lock.unlock()
        cancelBootstrapDeadline()
        cancelReconnect()
        lock.lock()
        backoffMs = reconnectBackoffInitialMs
        lock.unlock()
        waiter?.complete(.success(()))
        OperationTrace.event(
            logger: logger,
            action: "shower-wss-bootstrap",
            category: "network",
            outcome: "success",
            message: "wss live bootstrap completed"
        )
    }

    private func closeCurrent(clearLiveSnapshot: Bool) {
        lock.lock()
        generation += 1
        let task = socketTask
        socketTask = nil
        let session = socketSession
        socketSession = nil
        let deadline = bootstrapDeadlineTask
        bootstrapDeadlineTask = nil
        let ping = pingTask
        pingTask = nil
        let receive = receiveTask
        receiveTask = nil
        let waiter = snapshotWaiter
        snapshotWaiter = nil
        let failed = waiter != nil ? true : nil
        if clearLiveSnapshot {
            publishDisconnectedLocked(liveRefreshFailed: failed)
        } else {
            publishTransportConnectingLocked(liveRefreshFailed: failed)
        }
        lock.unlock()
        deadline?.cancel()
        ping?.cancel()
        receive?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        session?.invalidateAndCancel()
        waiter?.complete(.failure(ShowerBusinessError("连接已关闭")))
    }

    /// 引导失败统一终态：校验代次与连接条件后原子更新实时快照并取代 waiter，
    /// 释放锁后完成 waiter 并安排静默重连；代次不再匹配或条件不满足时不做任何事。
    @discardableResult
    private func terminateBootstrapFailure(
        error: Error,
        expectedGen: Int,
        requireIncomplete: Bool,
        timeout: Bool = false
    ) -> Bool {
        lock.lock()
        guard expectedGen == generation, policyShouldConnect, appForeground else {
            lock.unlock()
            return false
        }
        if requireIncomplete && hasCompletedLiveRefresh {
            lock.unlock()
            return false
        }
        hasCompletedLiveRefresh = false
        let waiter = snapshotWaiter
        snapshotWaiter = nil
        publishLiveStateLocked(isSocketConnected: false, liveRefreshFailed: true)
        generation += 1
        let task = socketTask
        socketTask = nil
        let session = socketSession
        socketSession = nil
        let ping = pingTask
        pingTask = nil
        let receive = receiveTask
        receiveTask = nil
        lock.unlock()
        ping?.cancel()
        receive?.cancel()
        task?.cancel(with: .goingAway, reason: nil)
        session?.invalidateAndCancel()
        if let waiter {
            if timeout {
                OperationTrace.failure(logger, error, "浴室引导等待超时")
            }
            waiter.complete(.failure(error))
        }
        bumpBackoffAndScheduleSilentReconnect()
        return true
    }

    private func failUnconnectedBootstrap(error: Error) {
        lock.lock()
        let waiter = snapshotWaiter
        snapshotWaiter = nil
        lock.unlock()
        guard let waiter else { return }
        stateStore.update { current in
            var next = current
            next.liveRefreshFailed = true
            return next
        }
        waiter.complete(.failure(error))
    }

    private func publishSocketOpenAwaitingLiveBootstrap() {
        lock.lock()
        hasCompletedLiveRefresh = false
        publishLiveStateLocked(isSocketConnected: true)
        lock.unlock()
    }

    private func publishTransportConnecting() {
        lock.lock()
        publishTransportConnectingLocked()
        lock.unlock()
    }

    private func publishTransportConnectingLocked(liveRefreshFailed: Bool? = nil) {
        hasCompletedLiveRefresh = false
        publishLiveStateLocked(isSocketConnected: false, liveRefreshFailed: liveRefreshFailed)
    }

    private func publishDisconnectedLocked(liveRefreshFailed: Bool? = nil) {
        hasCompletedLiveRefresh = false
        deviceOnline = false
        doors = []
        deviceVersion += 1
        doorsVersion += 1
        publishLiveStateLocked(isSocketConnected: false, liveRefreshFailed: liveRefreshFailed)
    }

    private func publishState(isSocketConnected: Bool) {
        lock.lock()
        publishLiveStateLocked(isSocketConnected: isSocketConnected)
        lock.unlock()
    }

    private func publishLiveStateLocked(isSocketConnected: Bool, liveRefreshFailed: Bool? = nil) {
        let connected = isSocketConnected
        let online = deviceOnline
        let currentDoors = doors
        let skew = clockSkewSeconds
        let completed = hasCompletedLiveRefresh
        stateStore.update { current in
            var next = current
            next.isSocketConnected = connected
            next.deviceOnline = online
            next.doors = currentDoors
            next.clockSkewSeconds = skew
            next.hasCompletedLiveRefresh = completed
            if let liveRefreshFailed {
                next.liveRefreshFailed = liveRefreshFailed
            }
            return next
        }
    }
}

/// 单连接 WebSocket 代理：将 URLSession 回调转发给对应代次的处理闭包。
private final class ShowerWebSocketDelegate: NSObject, URLSessionWebSocketDelegate {
    var onOpen: ((URLSessionWebSocketTask, URLSession) -> Void)?
    var onClosed: (() -> Void)?
    var onFailure: ((Error) -> Void)?

    func urlSession(
        _ session: URLSession,
        webSocketTask: URLSessionWebSocketTask,
        didOpenWithProtocol protocolName: String?
    ) {
        onOpen?(webSocketTask, session)
    }

    func urlSession(
        _ session: URLSession,
        webSocketTask: URLSessionWebSocketTask,
        didCloseWith closeCode: URLSessionWebSocketTask.CloseCode,
        reason: Data?
    ) {
        onClosed?()
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error {
            onFailure?(error)
        } else {
            onClosed?()
        }
    }
}