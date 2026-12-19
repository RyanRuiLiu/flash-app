package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerAuthSession
import com.ryanliu.flash.shower.data.ShowerTokenRefresher
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** 401 刷新重试回归测试：单次换票、失败不重试、匿名请求不触发刷新。 */
internal class ShowerAuthenticatorTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun unauthorized_retriesOnceWithRefreshedToken() {
        val refreshCalls = AtomicInteger(0)
        val failedTokens = mutableListOf<String>()
        val client =
            clientWithRefresher { failedToken ->
                refreshCalls.incrementAndGet()
                failedTokens += failedToken
                ShowerAuthSession(accessToken = "new-token", refreshToken = "refresh-1")
            }
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("{}"))

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url(server.url("/api/v1/devices"))
                        .header("Authorization", "Bearer old-token")
                        .build(),
                ).execute()

        response.use { assertEquals(200, it.code) }
        assertEquals(1, refreshCalls.get())
        assertEquals(listOf("old-token"), failedTokens)
        assertEquals("Bearer old-token", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer new-token", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun refreshFailure_returnsUnauthorizedWithoutRetry() {
        val refreshCalls = AtomicInteger(0)
        val client =
            clientWithRefresher {
                refreshCalls.incrementAndGet()
                null
            }
        server.enqueue(MockResponse().setResponseCode(401))

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url(server.url("/api/v1/devices"))
                        .header("Authorization", "Bearer old-token")
                        .build(),
                ).execute()

        response.use { assertEquals(401, it.code) }
        assertEquals(1, refreshCalls.get())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun anonymousUnauthorized_doesNotRefresh() {
        val refreshCalls = AtomicInteger(0)
        val client =
            clientWithRefresher {
                refreshCalls.incrementAndGet()
                ShowerAuthSession(accessToken = "new-token", refreshToken = "refresh-1")
            }
        server.enqueue(MockResponse().setResponseCode(401))

        val response =
            client
                .newCall(Request.Builder().url(server.url("/api/v1/devices")).build())
                .execute()

        response.use { assertEquals(401, it.code) }
        assertEquals(0, refreshCalls.get())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun retriedRequestStillUnauthorized_doesNotRefreshAgain() {
        val refreshCalls = AtomicInteger(0)
        val client =
            clientWithRefresher {
                refreshCalls.incrementAndGet()
                ShowerAuthSession(accessToken = "new-token", refreshToken = "refresh-1")
            }
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))

        val response =
            client
                .newCall(
                    Request
                        .Builder()
                        .url(server.url("/api/v1/devices"))
                        .header("Authorization", "Bearer old-token")
                        .build(),
                ).execute()

        response.use { assertEquals(401, it.code) }
        assertEquals(1, refreshCalls.get())
        assertEquals(2, server.requestCount)
    }

    private fun clientWithRefresher(refresher: ShowerTokenRefresher): OkHttpClient =
        OkHttpClient
            .Builder()
            .authenticator(ShowerAuthenticator(refresher))
            .build()
}
