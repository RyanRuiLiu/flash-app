package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerLiveState
import com.ryanliu.flash.shower.data.ShowerLiveStateStore
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import com.ryanliu.flash.shower.di.ShowerLiveOkHttpClient
import java.io.IOException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerLiveDataSource")

/**
 * 浴室 WSS 实时会话。
 *
 * - setPolicyShouldConnect：总开关 ∧ 可见 status 卡（由 Coordinator 写入）。
 * - setAppForeground：ProcessLifecycle；后台断线但冻结上一帧 Grid。
 * - 意外断线：liveRefreshFailed → 状态槽「加载失败」，指数退避静默重连。
 * - 连接建立后补取全量：/stream 仅推送增量，握手完成后不发初始状态，须待设备上报才有帧。
 * - 快照核对：健康会话下拉取 /devices 与 /doors，按推送版本合并（推送优先）。
 * - 引导生命周期（建连、超时、退避重连与 waiter 完成）由本类独占；任一终态 waiter 恰好完成一次。
 */
@Singleton
@Suppress("TooManyFunctions", "LargeClass")
class ShowerLiveDataSource
    @Inject
    constructor(
        @ShowerLiveOkHttpClient private val client: OkHttpClient,
        private val stateStore: ShowerLiveStateStore,
        @ShowerCoroutineScope private val scope: CoroutineScope,
        private val remoteDataSource: ShowerRemoteDataSource,
    ) {
        private val wssUrl = ShowerApiConfig.WSS_URL
        private val bootstrapTimeoutMs = ShowerApiConfig.BOOTSTRAP_TIMEOUT_MS

        private val policyShouldConnect = AtomicBoolean(false)
        private val appForeground = AtomicBoolean(true)
        private val generation = AtomicInteger(0)
        private val socketRef = AtomicReference<WebSocket?>(null)
        private val snapshotWaiters = AtomicReference<CompletableDeferred<Result<Unit>>?>(null)
        private val reconnectJob = AtomicReference<Job?>(null)
        private val bootstrapDeadlineJob = AtomicReference<Job?>(null)
        private val backoffMs = AtomicLong(RECONNECT_BACKOFF_INITIAL_MS)
        private val sessionEnsureHandler = AtomicReference<(() -> Unit)?>(null)

        /** 状态字段互斥：推送与快照核对并发改写同一组状态，发布与字段更新保持同一临界区顺序。 */
        private val stateLock = Any()

        /** 推送事实版本：每次应用推送即递增，供快照核对判断是否已被更新的事实覆盖。 */
        private val deviceVersion = AtomicLong(0)
        private val doorsVersion = AtomicLong(0)

        /** 快照核对去重：同一时刻只跑一次。 */
        private val reconcileInFlight = AtomicBoolean(false)

        private var deviceOnline: Boolean = false
        private var doors: List<ShowerDoor> = emptyList()
        private var clockSkewSeconds: Double = 0.0
        private var hasCompletedLiveRefresh: Boolean = false

        /** 注册会话 Ensure 回调（Coordinator：Mutex + inFlight）。 */
        fun setSessionEnsureHandler(handler: () -> Unit) {
            sessionEnsureHandler.set(handler)
        }

        /** 策略层是否应连接。 */
        fun setPolicyShouldConnect(connected: Boolean) {
            policyShouldConnect.set(connected)
            if (!connected) {
                cancelReconnect()
                closeCurrent(clearLiveSnapshot = true)
                OperationTrace.event(
                    logger = log,
                    action = "shower-wss-disconnect",
                    category = "network",
                    outcome = null,
                    message = "wss disconnected by policy",
                )
            }
        }

        /** 有效应连接：策略允许且 App 在前台。 */
        fun shouldStayConnected(): Boolean = policyShouldConnect.get() && appForeground.get()

        /** App 前后台切换。 */
        fun setAppForeground(foreground: Boolean) {
            val wasForeground = appForeground.getAndSet(foreground)
            if (!foreground && wasForeground) {
                pauseForBackground()
            } else if (foreground && !wasForeground) {
                cancelReconnect()
                backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
                sessionEnsureHandler.get()?.invoke()
            }
        }

        /** 强制断线再连。 */
        fun beginForceReconnect(): CompletableDeferred<Result<Unit>> {
            val waiter = CompletableDeferred<Result<Unit>>()
            if (!shouldStayConnected()) {
                closeCurrent(clearLiveSnapshot = true)
                val error = IllegalStateException("不应连接")
                stateStore.update { current -> current.copy(liveRefreshFailed = true) }
                waiter.complete(Result.failure(error))
                return waiter
            }
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            closeCurrent(clearLiveSnapshot = false)
            snapshotWaiters.set(waiter)
            openSocket()
            return waiter
        }

        /**
         * 默认网络变更：TCP 连接不跨网络存活，旧会话作废。
         * 重置退避并经 Coordinator 收敛重建；重建失败由既有指数退避重连收敛。
         */
        fun onDefaultNetworkChanged() {
            if (!shouldStayConnected()) {
                return
            }
            OperationTrace.event(
                logger = log,
                action = "shower-wss-reconnect",
                category = "network",
                outcome = null,
                message = "wss reconnect requested by default network change",
            )
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            closeCurrent(clearLiveSnapshot = false)
            sessionEnsureHandler.get()?.invoke()
        }

        private fun pauseForBackground() {
            cancelReconnect()
            var waiter: CompletableDeferred<Result<Unit>>? = null
            synchronized(stateLock) {
                generation.incrementAndGet()
                cancelBootstrapDeadline()
                socketRef.getAndSet(null)?.cancel()
                waiter = snapshotWaiters.getAndSet(null)
                publishStateLocked(
                    isSocketConnected = false,
                    liveRefreshFailed = if (waiter != null) true else null,
                )
            }
            waiter?.complete(
                Result.failure(IllegalStateException("已进入后台")),
            )
            OperationTrace.event(
                logger = log,
                action = "shower-wss-disconnect",
                category = "network",
                outcome = null,
                message = "wss paused while app in background",
            )
        }

        private fun openSocket() {
            if (shouldStayConnected()) {
                openSocketInternal()
            } else {
                failUnconnectedBootstrap()
            }
        }

        private fun failUnconnectedBootstrap() {
            val waiter = snapshotWaiters.getAndSet(null)
            if (waiter != null) {
                val error = IllegalStateException("不应连接")
                stateStore.update { current -> current.copy(liveRefreshFailed = true) }
                waiter.complete(Result.failure(error))
            }
        }

        private fun openSocketInternal() {
            OperationTrace.event(
                logger = log,
                action = "shower-wss-connect",
                category = "network",
                outcome = null,
                message = "wss connecting",
            )
            val gen = generation.incrementAndGet()
            publishTransportConnecting()
            val request = Request.Builder().url(wssUrl).build()
            val listener =
                ShowerWebSocketLogging.wrapListener(
                    delegate =
                        object : WebSocketListener() {
                            override fun onOpen(
                                webSocket: WebSocket,
                                response: Response,
                            ) {
                                if (gen != generation.get()) {
                                    webSocket.close(NORMAL_CLOSE_CODE, null)
                                } else {
                                    // 不向该连接发送任何帧：服务端据此探测断连。
                                    publishSocketOpenAwaitingLiveBootstrap()
                                    OperationTrace.event(
                                        logger = log,
                                        action = "shower-wss-connect",
                                        category = "network",
                                        outcome = "success",
                                        message = "wss connected",
                                    )
                                    refreshInitialState(gen)
                                }
                            }

                            override fun onMessage(
                                webSocket: WebSocket,
                                text: String,
                            ) {
                                if (gen == generation.get()) {
                                    handleMessage(text, gen)
                                }
                            }

                            override fun onClosing(
                                webSocket: WebSocket,
                                code: Int,
                                reason: String,
                            ) {
                                webSocket.close(code, reason)
                            }

                            override fun onClosed(
                                webSocket: WebSocket,
                                code: Int,
                                reason: String,
                            ) {
                                onSocketGone(gen)
                            }

                            override fun onFailure(
                                webSocket: WebSocket,
                                t: Throwable,
                                response: Response?,
                            ) {
                                if (gen == generation.get()) {
                                    OperationTrace.event(
                                        logger = log,
                                        action = "shower-wss-connect",
                                        category = "network",
                                        outcome = "failure",
                                        message = "wss failure: {}",
                                        t.message,
                                        t,
                                    )
                                    onSocketGone(gen, t)
                                }
                            }
                        },
                )
            val socket =
                ShowerWebSocketLogging.wrapSocket(
                    socket = client.newWebSocket(request, listener),
                )
            val installed =
                synchronized(stateLock) {
                    if (gen == generation.get()) {
                        socketRef.getAndSet(null)?.cancel()
                        socketRef.set(socket)
                        true
                    } else {
                        false
                    }
                }
            if (installed) {
                armBootstrapDeadline(gen)
            } else {
                socket.cancel()
            }
        }

        // 连接建立后补取全量：设备在线标志与喷头列表。已在推送中（hasCompletedLiveRefresh）
        // 或代次已变更时整体作废：推送为更新的事实，后到的 REST 不得覆盖。
        private fun refreshInitialState(gen: Int) {
            scope.launch {
                OperationTrace.run(
                    log,
                    "shower-initial-state",
                    "network",
                    freshTrace = true,
                ) {
                    if (gen != generation.get() || !shouldStayConnected() ||
                        isLiveBootstrapCompleted()
                    ) {
                        OperationTrace.outcome(log, "unknown", "shower initial state skipped")
                        return@run
                    }
                    val deviceVersionAtStart = deviceVersion.get()
                    val doorsVersionAtStart = doorsVersion.get()
                    val (devicesResult, doorsResult) = fetchDeviceAndDoors()
                    if (gen != generation.get() ||
                        !shouldStayConnected() ||
                        isLiveBootstrapCompleted()
                    ) {
                        OperationTrace.outcome(log, "unknown", "shower initial state skipped")
                        return@run
                    }
                    val online =
                        devicesResult.getOrNull()?.let { raw ->
                            ShowerLiveMapping.parseDeviceOnline(raw, ShowerApiConfig.DEVICE_ID)
                        }
                    val fetchedDoors =
                        doorsResult.getOrNull()?.let { raw ->
                            ShowerLiveMapping.parseDoorsResponse(raw)
                        }
                    if (online == null && fetchedDoors == null) {
                        val error = IOException("shower initial state unavailable")
                        failure(error, "shower initial state unavailable")
                        terminateBootstrapFailure(
                            error = error,
                            expectedGen = gen,
                            requireIncomplete = true,
                        )
                        return@run
                    }
                    applySnapshot(
                        online = online,
                        fetchedDoors = fetchedDoors,
                        deviceVersionAtStart = deviceVersionAtStart,
                        doorsVersionAtStart = doorsVersionAtStart,
                    )
                    finalizeLiveBootstrapAndReleaseSnapshotWaiters(expectedGen = gen)
                    val snapshot = liveStateSnapshot()
                    success(
                        "shower initial state loaded online={} doors={}",
                        snapshot.deviceOnline,
                        snapshot.doors.size,
                    )
                }
            }
        }

        /**
         * 权威快照核对：拉取设备在线标志与喷头列表，按推送版本栅栏合并。
         *
         * 只核对，不改首屏/失败状态；推送期间到达的事实优先，后到的快照不覆盖。
         * 失败返回 failure 供刷新执行器重试；会话未就绪或已有核对在途时直接成功。
         */
        suspend fun reconcileSnapshot(): Result<Unit> =
            if (!shouldStayConnected() ||
                !isLiveBootstrapCompleted() ||
                !reconcileInFlight.compareAndSet(false, true)
            ) {
                Result.success(Unit)
            } else {
                try {
                    reconcileOnce()
                } finally {
                    reconcileInFlight.set(false)
                }
            }

        private suspend fun fetchDeviceAndDoors(): Pair<Result<String>, Result<String>> =
            coroutineScope {
                val devices =
                    async {
                        remoteDataSource.getJson(ShowerApiConfig.PATH_DEVICES)
                    }
                val doors =
                    async {
                        remoteDataSource.getJson(ShowerApiConfig.PATH_DOORS)
                    }
                devices.await() to doors.await()
            }

        private suspend fun reconcileOnce(): Result<Unit> =
            OperationTrace.run(log, "shower-snapshot-reconcile", "network") {
                val gen = generation.get()
                val deviceVersionAtStart = deviceVersion.get()
                val doorsVersionAtStart = doorsVersion.get()
                val (devicesResult, doorsResult) = fetchDeviceAndDoors()
                val online =
                    devicesResult.getOrNull()?.let { raw ->
                        ShowerLiveMapping.parseDeviceOnline(raw, ShowerApiConfig.DEVICE_ID)
                    }
                val fetchedDoors =
                    doorsResult.getOrNull()?.let { raw ->
                        ShowerLiveMapping.parseDoorsResponse(raw)
                    }
                if (online == null && fetchedDoors == null) {
                    failure(null, "shower snapshot unavailable")
                    return@run Result.failure(
                        IOException("shower snapshot unavailable"),
                    )
                }
                if (gen != generation.get() ||
                    !shouldStayConnected() ||
                    !isLiveBootstrapCompleted()
                ) {
                    success("shower snapshot discarded after session change")
                    return@run Result.success(Unit)
                }
                val applied =
                    applySnapshot(
                        online = online,
                        fetchedDoors = fetchedDoors,
                        deviceVersionAtStart = deviceVersionAtStart,
                        doorsVersionAtStart = doorsVersionAtStart,
                    )
                if (applied) {
                    publishState(isSocketConnected = socketRef.get() != null)
                }
                val snapshot = liveStateSnapshot()
                success(
                    "shower snapshot reconciled online={} doors={} applied={}",
                    snapshot.deviceOnline,
                    snapshot.doors.size,
                    applied,
                )
                Result.success(Unit)
            }

        /** 按推送版本栅栏应用快照字段；返回是否有字段落地。 */
        private fun applySnapshot(
            online: Boolean?,
            fetchedDoors: List<ShowerDoor>?,
            deviceVersionAtStart: Long,
            doorsVersionAtStart: Long,
        ): Boolean {
            var applied = false
            synchronized(stateLock) {
                if (online != null && deviceVersion.get() == deviceVersionAtStart) {
                    deviceOnline = online
                    applied = true
                }
                if (fetchedDoors != null && doorsVersion.get() == doorsVersionAtStart) {
                    doors = fetchedDoors
                    applied = true
                }
            }
            return applied
        }

        /** 设备恢复在线且喷头列表为空时补一次快照核对；失败由下一次刷新兜底。 */
        private fun requestSnapshotReconcile() {
            if (!isLiveBootstrapCompleted() || !shouldStayConnected()) {
                return
            }
            scope.launch {
                reconcileSnapshot()
            }
        }

        private fun handleMessage(
            text: String,
            gen: Int = generation.get(),
        ) {
            val message =
                ShowerLiveMapping.parseObject(text)
                    ?: run {
                        OperationTrace.event(
                            logger = log,
                            action = "shower-wss-parse",
                            category = "network",
                            outcome = "failure",
                            message = "wss message parse failed",
                        )
                        return
                    }
            ShowerLiveMapping
                .calibrateClockSkew(message, clockSeconds())
                ?.let { skew ->
                    synchronized(stateLock) {
                        clockSkewSeconds = skew
                    }
                }
            when (ShowerLiveMapping.messageType(message)) {
                ShowerLiveMapping.TYPE_DOOR_UPDATE -> handleDoorUpdate(message, gen)
                ShowerLiveMapping.TYPE_DEVICE_UPDATE -> handleDeviceUpdate(message)
            }
        }

        private fun handleDoorUpdate(
            message: JsonObject,
            gen: Int,
        ) {
            val parsed = ShowerLiveMapping.parseDoorUpdate(message)
            if (parsed == null) {
                OperationTrace.event(
                    logger = log,
                    action = "shower-wss-door-update",
                    category = "network",
                    outcome = "failure",
                    message = "wss door.update missing doors field, ignored",
                )
            } else {
                val shouldFinalize =
                    synchronized(stateLock) {
                        doors = parsed
                        doorsVersion.incrementAndGet()
                        !hasCompletedLiveRefresh
                    }
                if (shouldFinalize) {
                    finalizeLiveBootstrapAndReleaseSnapshotWaiters(expectedGen = gen)
                } else {
                    publishState(isSocketConnected = true)
                }
            }
        }

        private fun handleDeviceUpdate(message: JsonObject) {
            val online = ShowerLiveMapping.parseDeviceUpdateOnline(message)
            var shouldReconcile = false
            if (online != null) {
                synchronized(stateLock) {
                    val recovered = !deviceOnline && online
                    deviceOnline = online
                    deviceVersion.incrementAndGet()
                    if (!online) {
                        doors = emptyList()
                        doorsVersion.incrementAndGet()
                    }
                    shouldReconcile = recovered && doors.isEmpty()
                }
            }
            publishState(isSocketConnected = true)
            if (shouldReconcile) {
                requestSnapshotReconcile()
            }
        }

        private fun onSocketGone(
            gen: Int,
            error: Throwable? = null,
        ) {
            if (gen != generation.get()) {
                return
            }
            socketRef.set(null)
            if (!shouldStayConnected()) {
                return
            }
            OperationTrace.event(
                logger = log,
                action = "shower-wss-disconnect",
                category = "network",
                outcome = null,
                message = "wss connection lost",
            )
            terminateBootstrapFailure(
                error = error ?: IOException("连接已关闭"),
                expectedGen = gen,
                requireIncomplete = false,
            )
        }

        /**
         * 引导失败统一终态：在状态锁内校验代次与连接条件，原子更新实时快照并取代 waiter，
         * 释放锁后完成 waiter 并安排静默重连；代次不再匹配或条件不满足时不做任何事。
         */
        private fun terminateBootstrapFailure(
            error: Throwable,
            expectedGen: Int,
            requireIncomplete: Boolean,
            timeout: Boolean = false,
        ): Boolean {
            var waiter: CompletableDeferred<Result<Unit>>? = null
            var socket: WebSocket? = null
            val accepted =
                synchronized(stateLock) {
                    if (expectedGen != generation.get() || !shouldStayConnected()) {
                        false
                    } else if (requireIncomplete && hasCompletedLiveRefresh) {
                        false
                    } else {
                        hasCompletedLiveRefresh = false
                        waiter = snapshotWaiters.getAndSet(null)
                        stateStore.update { current ->
                            current.copy(
                                isSocketConnected = false,
                                deviceOnline = deviceOnline,
                                doors = doors,
                                clockSkewSeconds = clockSkewSeconds,
                                hasCompletedLiveRefresh = false,
                                liveRefreshFailed = true,
                            )
                        }
                        generation.incrementAndGet()
                        socket = socketRef.getAndSet(null)
                        true
                    }
                }
            if (!accepted) {
                return false
            }
            socket?.cancel()
            waiter?.let { pending ->
                if (timeout) {
                    OperationTrace.failure(log, error, "浴室引导等待超时")
                }
                pending.complete(Result.failure(error))
            }
            bumpBackoffAndScheduleSilentReconnect()
            return true
        }

        private fun closeCurrent(clearLiveSnapshot: Boolean) {
            var waiter: CompletableDeferred<Result<Unit>>? = null
            var socket: WebSocket? = null
            synchronized(stateLock) {
                generation.incrementAndGet()
                cancelBootstrapDeadline()
                socket = socketRef.getAndSet(null)
                waiter = snapshotWaiters.getAndSet(null)
                val failed = if (waiter != null) true else null
                if (clearLiveSnapshot) {
                    publishDisconnectedLocked(liveRefreshFailed = failed)
                } else {
                    publishTransportConnectingLocked(liveRefreshFailed = failed)
                }
            }
            socket?.cancel()
            waiter?.complete(Result.failure(IllegalStateException("连接已关闭")))
        }

        private fun bumpBackoffAndScheduleSilentReconnect() {
            val delayMs = backoffMs.get()
            backoffMs.set((delayMs * 2L).coerceAtMost(RECONNECT_BACKOFF_MAX_MS))
            scheduleSilentReconnectAfter(delayMs)
        }

        private fun scheduleSilentReconnectAfter(delayMs: Long) {
            if (!shouldStayConnected()) {
                return
            }
            if (socketRef.get() != null) {
                return
            }
            cancelReconnect()
            OperationTrace.event(
                logger = log,
                action = "shower-wss-reconnect",
                category = "network",
                outcome = null,
                message = "wss reconnect scheduled after {} ms",
                delayMs,
            )
            val job =
                scope.launch {
                    delay(delayMs)
                    if (!shouldStayConnected() || socketRef.get() != null) {
                        return@launch
                    }
                    openSocket()
                }
            reconnectJob.set(job)
        }

        private fun cancelReconnect() {
            reconnectJob.getAndSet(null)?.cancel()
        }

        private fun armBootstrapDeadline(gen: Int) {
            cancelBootstrapDeadline()
            val job =
                scope.launch {
                    delay(bootstrapTimeoutMs)
                    terminateBootstrapFailure(
                        error = TimeoutException(),
                        expectedGen = gen,
                        requireIncomplete = true,
                        timeout = true,
                    )
                }
            bootstrapDeadlineJob.set(job)
        }

        private fun cancelBootstrapDeadline() {
            bootstrapDeadlineJob.getAndSet(null)?.cancel()
        }

        private fun finalizeLiveBootstrapAndReleaseSnapshotWaiters(expectedGen: Int? = null) {
            var waiter: CompletableDeferred<Result<Unit>>? = null
            val finalized =
                synchronized(stateLock) {
                    if (expectedGen != null && expectedGen != generation.get()) {
                        false
                    } else if (hasCompletedLiveRefresh) {
                        false
                    } else {
                        hasCompletedLiveRefresh = true
                        stateStore.update { current ->
                            current.copy(
                                isSocketConnected = true,
                                deviceOnline = deviceOnline,
                                doors = doors,
                                clockSkewSeconds = clockSkewSeconds,
                                hasCompletedLiveRefresh = true,
                                liveRefreshFailed = false,
                            )
                        }
                        waiter = snapshotWaiters.getAndSet(null)
                        true
                    }
                }
            if (!finalized) {
                return
            }
            cancelBootstrapDeadline()
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            waiter?.complete(Result.success(Unit))
            OperationTrace.event(
                logger = log,
                action = "shower-wss-bootstrap",
                category = "network",
                outcome = "success",
                message = "wss live bootstrap completed",
            )
        }

        private fun publishSocketOpenAwaitingLiveBootstrap() {
            synchronized(stateLock) {
                hasCompletedLiveRefresh = false
                publishStateLocked(isSocketConnected = true)
            }
        }

        private fun publishTransportConnecting() {
            synchronized(stateLock) {
                publishTransportConnectingLocked()
            }
        }

        private fun publishTransportConnectingLocked(liveRefreshFailed: Boolean? = null) {
            hasCompletedLiveRefresh = false
            publishStateLocked(isSocketConnected = false, liveRefreshFailed = liveRefreshFailed)
        }

        private fun publishDisconnectedLocked(liveRefreshFailed: Boolean? = null) {
            hasCompletedLiveRefresh = false
            deviceOnline = false
            doors = emptyList()
            deviceVersion.incrementAndGet()
            doorsVersion.incrementAndGet()
            publishStateLocked(isSocketConnected = false, liveRefreshFailed = liveRefreshFailed)
        }

        private fun publishState(isSocketConnected: Boolean) {
            synchronized(stateLock) {
                publishStateLocked(isSocketConnected = isSocketConnected)
            }
        }

        private fun publishStateLocked(
            isSocketConnected: Boolean,
            liveRefreshFailed: Boolean? = null,
        ) {
            stateStore.update { current ->
                current.copy(
                    isSocketConnected = isSocketConnected,
                    deviceOnline = deviceOnline,
                    doors = doors,
                    clockSkewSeconds = clockSkewSeconds,
                    hasCompletedLiveRefresh = hasCompletedLiveRefresh,
                    liveRefreshFailed = liveRefreshFailed ?: current.liveRefreshFailed,
                )
            }
        }

        private fun isLiveBootstrapCompleted(): Boolean =
            synchronized(stateLock) { hasCompletedLiveRefresh }

        private fun liveStateSnapshot(): ShowerLiveState = stateStore.liveState.value

        private fun clockSeconds(): Double = System.currentTimeMillis() / MILLIS_PER_SECOND

        private companion object {
            const val MILLIS_PER_SECOND = 1000.0
            const val NORMAL_CLOSE_CODE = 1000
            const val RECONNECT_BACKOFF_INITIAL_MS = 1_000L
            const val RECONNECT_BACKOFF_MAX_MS = 30_000L
        }
    }
