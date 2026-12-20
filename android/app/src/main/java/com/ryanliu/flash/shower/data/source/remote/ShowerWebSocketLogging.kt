package com.ryanliu.flash.shower.data.source.remote

import org.slf4j.LoggerFactory

/** WSS 帧日志：包一层 WebSocketListener / WebSocket，仅记录帧类型与长度；logback 为 OkHttp-WSS 开启 DEBUG 级别落盘。 */
internal object ShowerWebSocketLogging {
    const val LOG_TAG: String = "OkHttp-WSS"
    private val log = LoggerFactory.getLogger(LOG_TAG)

    fun wrapListener(
        delegate: okhttp3.WebSocketListener,
        logger: (String) -> Unit = defaultLogger,
    ): okhttp3.WebSocketListener = LoggingWebSocketListener(delegate, logger)

    fun wrapSocket(
        socket: okhttp3.WebSocket,
        logger: (String) -> Unit = defaultLogger,
    ): okhttp3.WebSocket = LoggingWebSocket(socket, logger)

    private val defaultLogger: (String) -> Unit = { message ->
        log.debug(message)
    }
}

internal class LoggingWebSocketListener(
    private val delegate: okhttp3.WebSocketListener,
    private val logger: (String) -> Unit,
) : okhttp3.WebSocketListener() {
    override fun onOpen(
        webSocket: okhttp3.WebSocket,
        response: okhttp3.Response,
    ) {
        logger("--> WSS OPEN ${response.code} ${response.message}")
        delegate.onOpen(webSocket, response)
    }

    override fun onMessage(
        webSocket: okhttp3.WebSocket,
        text: String,
    ) {
        logger("<-- WSS TEXT (${text.length} chars)")
        delegate.onMessage(webSocket, text)
    }

    override fun onMessage(
        webSocket: okhttp3.WebSocket,
        bytes: okio.ByteString,
    ) {
        logger("<-- WSS BYTES (${bytes.size} bytes)")
        delegate.onMessage(webSocket, bytes)
    }

    override fun onClosing(
        webSocket: okhttp3.WebSocket,
        code: Int,
        reason: String,
    ) {
        logger("<-- WSS CLOSING $code $reason")
        delegate.onClosing(webSocket, code, reason)
    }

    override fun onClosed(
        webSocket: okhttp3.WebSocket,
        code: Int,
        reason: String,
    ) {
        logger("<-- WSS CLOSED $code $reason")
        delegate.onClosed(webSocket, code, reason)
    }

    override fun onFailure(
        webSocket: okhttp3.WebSocket,
        t: Throwable,
        response: okhttp3.Response?,
    ) {
        val status = response?.let { item -> "${item.code} ${item.message}" } ?: "no-response"
        logger("<-- WSS FAILURE $status ${t.javaClass.simpleName}: ${t.message}")
        delegate.onFailure(webSocket, t, response)
    }
}

internal class LoggingWebSocket(
    private val delegate: okhttp3.WebSocket,
    private val logger: (String) -> Unit,
) : okhttp3.WebSocket {
    override fun request() = delegate.request()

    override fun queueSize() = delegate.queueSize()

    override fun send(text: String): Boolean {
        logger("--> WSS TEXT (${text.length} chars)")
        return delegate.send(text)
    }

    override fun send(bytes: okio.ByteString): Boolean {
        logger("--> WSS BYTES (${bytes.size} bytes)")
        return delegate.send(bytes)
    }

    override fun close(
        code: Int,
        reason: String?,
    ): Boolean {
        logger("--> WSS CLOSE $code ${reason.orEmpty()}")
        return delegate.close(code, reason)
    }

    override fun cancel() {
        logger("--> WSS CANCEL")
        delegate.cancel()
    }
}
