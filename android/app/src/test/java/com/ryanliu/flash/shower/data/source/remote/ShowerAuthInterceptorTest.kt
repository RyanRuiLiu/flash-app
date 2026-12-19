package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerAuthSession
import com.ryanliu.flash.shower.data.ShowerAuthSessionHolder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 浴室鉴权拦截器回归测试：Bearer 注入、匿名发出、水合门控。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class ShowerAuthInterceptorTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private val sessionHolder = ShowerAuthSessionHolder()

    @Before
    fun setUp() {
        sessionHolder.markHydrated()
        server = MockWebServer()
        server.start()
        client =
            OkHttpClient
                .Builder()
                .addInterceptor(ShowerAuthInterceptor(sessionHolder))
                .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun intercept_withSession_setsBearer() {
        sessionHolder.set(
            ShowerAuthSession(accessToken = "token-1", refreshToken = "refresh-1"),
        )
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(
                Request.Builder().url(server.url("/api/v1/devices")).build(),
            ).execute()
            .use {}
        assertEquals("Bearer token-1", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun intercept_withoutSession_anonymous() {
        sessionHolder.set(ShowerAuthSession())
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(
                Request.Builder().url(server.url("/api/v1/devices")).build(),
            ).execute()
            .use {}
        assertNull(server.takeRequest().getHeader("Authorization"))
    }
}
