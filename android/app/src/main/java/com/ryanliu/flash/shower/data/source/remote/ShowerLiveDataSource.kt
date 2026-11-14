package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerRepository
import com.ryanliu.flash.shower.di.ShowerCoroutineScope
import com.ryanliu.flash.shower.di.ShowerLiveOkHttpClient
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * 浴室 WSS 实时会话。
 *
 * - setPolicyShouldConnect：总开关 ∧ 可见 status 卡（由 Coordinator 写入）。
 * - setAppForeground：ProcessLifecycle；后台断线但冻结上一帧 Grid。
 * - 意外断线：liveRefreshFailed → UI「—」，指数退避静默重连。
 * - 连接建立后补取全量：/stream 仅推送增量，握手完成后不发初始状态，须待设备上报才有帧。
 */
@Singleton
@Suppress("TooManyFunctions")
class ShowerLiveDataSource
    @Inject
    constructor(
        @ShowerLiveOkHttpClient private val client: OkHttpClient,
        private val repository: ShowerRepository,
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

        @Volatile
        private var deviceOnline: Boolean = false

        @Volatile
        private var doors: List<ShowerDoor> = emptyList()

        @Volatile
        private var clockSkewSeconds: Double = 0.0

        @Volatile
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
            }
        }

        fun policyShouldConnect(): Boolean = policyShouldConnect.get()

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

        fun isAppForeground(): Boolean = appForeground.get()

        /** 强制断线再连。 */
        fun beginForceReconnect(): CompletableDeferred<Result<Unit>> {
            val waiter = CompletableDeferred<Result<Unit>>()
            if (!shouldStayConnected()) {
                closeCurrent(clearLiveSnapshot = true)
                waiter.complete(Result.failure(IllegalStateException("不应连接")))
                return waiter
            }
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            closeCurrent(clearLiveSnapshot = false)
            snapshotWaiters.set(waiter)
            openSocket()
            return waiter
        }

        /** Ensure：有活跃 socket 且已 bootstrap → success；否则开连/复用 waiter。 */
        fun beginEnsureConnected(): CompletableDeferred<Result<Unit>> {
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            val waiter =
                when {
                    !shouldStayConnected() -> {
                        closeCurrent(clearLiveSnapshot = true)
                        CompletableDeferred(
                            value = Result.failure(IllegalStateException("不应连接")),
                        )
                    }

                    socketRef.get() != null && hasCompletedLiveRefresh -> {
                        CompletableDeferred(value = Result.success(Unit))
                    }

                    else -> {
                        val pending =
                            snapshotWaiters.get()?.takeIf { item -> !item.isCompleted }
                        if (pending != null) {
                            pending
                        } else {
                            val created = CompletableDeferred<Result<Unit>>()
                            snapshotWaiters.set(created)
                            if (socketRef.get() == null) {
                                openSocket()
                            } else {
                                armBootstrapDeadline(generation.get())
                            }
                            created
                        }
                    }
                }
            return waiter
        }

        suspend fun forceReconnectAndAwaitSnapshot(): Result<Unit> = beginForceReconnect().await()

        /** 网络可用时：重置退避并请求 Coordinator Ensure。 */
        fun onNetworkAvailable() {
            if (!shouldStayConnected()) {
                return
            }
            if (socketRef.get() != null && hasCompletedLiveRefresh) {
                return
            }
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            sessionEnsureHandler.get()?.invoke()
        }

        fun hasActiveSocket(): Boolean = socketRef.get() != null

        /** 关开关 / 无可见卡：清空快照并停止重连。 */
        fun disconnect() {
            policyShouldConnect.set(false)
            cancelReconnect()
            closeCurrent(clearLiveSnapshot = true)
        }

        private fun pauseForBackground() {
            cancelReconnect()
            generation.incrementAndGet()
            cancelBootstrapDeadline()
            socketRef.getAndSet(null)?.cancel()
            snapshotWaiters.getAndSet(null)?.complete(
                Result.failure(IllegalStateException("已进入后台")),
            )
            publishSocketPaused()
        }

        private fun openSocket() {
            if (!shouldStayConnected()) {
                return
            }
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
                                    return
                                }
                                // 不向该连接发送任何帧：服务端据此探测断连。
                                publishSocketOpenAwaitingLiveBootstrap()
                                refreshInitialState(gen)
                            }

                            override fun onMessage(
                                webSocket: WebSocket,
                                text: String,
                            ) {
                                if (gen != generation.get()) {
                                    return
                                }
                                handleMessage(text)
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
                                if (gen != generation.get()) {
                                    return
                                }
                                failWaiters(t)
                                onSocketGone(gen)
                            }
                        },
                    enabled = SHOW_WSS_LOGS,
                )
            val socket =
                ShowerWebSocketLogging.wrapSocket(
                    socket = client.newWebSocket(request, listener),
                    enabled = SHOW_WSS_LOGS,
                )
            socketRef.getAndSet(null)?.cancel()
            socketRef.set(socket)
            armBootstrapDeadline(gen)
        }

        // 连接建立后补取全量：设备在线标志与喷头列表。已在推送中（hasCompletedLiveRefresh）
        // 或代次已变更时整体作废：推送为更新的事实，后到的 REST 不得覆盖。
        private fun refreshInitialState(gen: Int) {
            scope.launch {
                if (gen != generation.get() || !shouldStayConnected() || hasCompletedLiveRefresh) {
                    return@launch
                }
                val devicesResult = remoteDataSource.getJson(ShowerApiConfig.PATH_DEVICES)
                val doorsResult = remoteDataSource.getJson(ShowerApiConfig.PATH_DOORS)
                if (gen != generation.get() || !shouldStayConnected() || hasCompletedLiveRefresh) {
                    return@launch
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
                    return@launch
                }
                if (online != null) {
                    deviceOnline = online
                }
                if (fetchedDoors != null) {
                    doors = fetchedDoors
                }
                finalizeLiveBootstrapAndReleaseSnapshotWaiters()
            }
        }

        private fun handleMessage(text: String) {
            val message = ShowerLiveMapping.parseObject(text) ?: return
            ShowerLiveMapping
                .calibrateClockSkew(message, clockSeconds())
                ?.let { skew -> clockSkewSeconds = skew }
            when (ShowerLiveMapping.messageType(message)) {
                ShowerLiveMapping.TYPE_DOOR_UPDATE -> {
                    doors = ShowerLiveMapping.parseDoorUpdate(message)
                    if (!hasCompletedLiveRefresh) {
                        finalizeLiveBootstrapAndReleaseSnapshotWaiters()
                    } else {
                        publishState(isSocketConnected = true)
                    }
                }

                ShowerLiveMapping.TYPE_DEVICE_UPDATE -> {
                    val online = ShowerLiveMapping.parseDeviceUpdateOnline(message)
                    if (online == true) {
                        deviceOnline = true
                    } else if (online == false) {
                        deviceOnline = false
                        doors = emptyList()
                    }
                    publishState(isSocketConnected = true)
                }
            }
        }

        private fun onSocketGone(gen: Int) {
            if (gen != generation.get()) {
                return
            }
            socketRef.set(null)
            if (shouldStayConnected()) {
                markLiveSessionFailedWithoutToast()
                hasCompletedLiveRefresh = false
                repository.publishLiveState(
                    isSocketConnected = false,
                    deviceOnline = deviceOnline,
                    doors = doors,
                    clockSkewSeconds = clockSkewSeconds,
                    hasCompletedLiveRefresh = false,
                )
                bumpBackoffAndScheduleSilentReconnect()
            }
        }

        private fun markLiveSessionFailedWithoutToast() {
            repository.applyLiveRefreshOutcome(
                result =
                    Result.failure(
                        java.io.IOException(ShowerApiConfig.NETWORK_FAILURE_MESSAGE),
                    ),
                errorMessage = null,
            )
        }

        private fun closeCurrent(clearLiveSnapshot: Boolean) {
            generation.incrementAndGet()
            cancelBootstrapDeadline()
            socketRef.getAndSet(null)?.cancel()
            snapshotWaiters.getAndSet(null)?.complete(
                Result.failure(IllegalStateException("连接已关闭")),
            )
            if (clearLiveSnapshot) {
                publishDisconnected()
            } else {
                publishTransportConnecting()
            }
        }

        private fun failWaiters(error: Throwable) {
            snapshotWaiters.getAndSet(null)?.complete(Result.failure(error))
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
                    if (gen != generation.get() ||
                        !shouldStayConnected() ||
                        hasCompletedLiveRefresh
                    ) {
                        return@launch
                    }
                    val timeout = TimeoutException()
                    failWaiters(timeout)
                    repository.applyLiveRefreshOutcome(
                        result = Result.failure(timeout),
                        errorMessage = null,
                    )
                    clearHungSocketRef()
                    bumpBackoffAndScheduleSilentReconnect()
                }
            bootstrapDeadlineJob.set(job)
        }

        private fun clearHungSocketRef() {
            generation.incrementAndGet()
            socketRef.getAndSet(null)?.cancel()
        }

        private fun cancelBootstrapDeadline() {
            bootstrapDeadlineJob.getAndSet(null)?.cancel()
        }

        private fun finalizeLiveBootstrapAndReleaseSnapshotWaiters() {
            cancelBootstrapDeadline()
            cancelReconnect()
            backoffMs.set(RECONNECT_BACKOFF_INITIAL_MS)
            hasCompletedLiveRefresh = true
            repository.applyLiveRefreshOutcome(
                result = Result.success(Unit),
                errorMessage = null,
            )
            publishState(isSocketConnected = true)
            snapshotWaiters.getAndSet(null)?.complete(Result.success(Unit))
        }

        private fun publishSocketOpenAwaitingLiveBootstrap() {
            hasCompletedLiveRefresh = false
            repository.publishLiveState(
                isSocketConnected = true,
                deviceOnline = deviceOnline,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                hasCompletedLiveRefresh = false,
            )
        }

        private fun publishTransportConnecting() {
            hasCompletedLiveRefresh = false
            repository.publishLiveState(
                isSocketConnected = false,
                deviceOnline = deviceOnline,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                hasCompletedLiveRefresh = false,
            )
        }

        private fun publishSocketPaused() {
            repository.publishLiveState(
                isSocketConnected = false,
                deviceOnline = deviceOnline,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                hasCompletedLiveRefresh = hasCompletedLiveRefresh,
            )
        }

        private fun publishDisconnected() {
            hasCompletedLiveRefresh = false
            deviceOnline = false
            doors = emptyList()
            repository.publishLiveState(
                isSocketConnected = false,
                deviceOnline = false,
                doors = emptyList(),
                clockSkewSeconds = clockSkewSeconds,
                hasCompletedLiveRefresh = false,
            )
        }

        private fun publishState(isSocketConnected: Boolean) {
            repository.publishLiveState(
                isSocketConnected = isSocketConnected,
                deviceOnline = deviceOnline,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                hasCompletedLiveRefresh = hasCompletedLiveRefresh,
            )
        }

        private fun clockSeconds(): Double = System.currentTimeMillis() / MILLIS_PER_SECOND

        private companion object {
            const val SHOW_WSS_LOGS = true
            const val MILLIS_PER_SECOND = 1000.0
            const val NORMAL_CLOSE_CODE = 1000
            const val RECONNECT_BACKOFF_INITIAL_MS = 1_000L
            const val RECONNECT_BACKOFF_MAX_MS = 30_000L
        }
    }
