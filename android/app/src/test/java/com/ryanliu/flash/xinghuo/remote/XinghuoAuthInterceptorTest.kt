package com.ryanliu.flash.xinghuo.remote

import com.ryanliu.flash.xinghuo.core.XinghuoSession
import com.ryanliu.flash.xinghuo.core.XinghuoSessionHolder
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

/** 星火鉴权拦截器回归测试：Bearer 注入、匿名发出、水合门控。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class XinghuoAuthInterceptorTest {
    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient
    private val sessionHolder = XinghuoSessionHolder()

    @Before
    fun setUp() {
        sessionHolder.markHydrated()
        server = MockWebServer()
        server.start()
        client =
            OkHttpClient
                .Builder()
                .addInterceptor(XinghuoAuthInterceptor(sessionHolder))
                .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun intercept_withToken_setsBearer() {
        sessionHolder.set(XinghuoSession(token = "tk-1"))
        server.enqueue(MockResponse().setBody("{}"))
        client.newCall(Request.Builder().url(server.url("/api/login")).build()).execute().use {}
        assertEquals("Bearer tk-1", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun intercept_withoutToken_anonymous() {
        sessionHolder.set(XinghuoSession())
        server.enqueue(MockResponse().setBody("{}"))
        client.newCall(Request.Builder().url(server.url("/api/login")).build()).execute().use {}
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun intercept_tokenTrimmed() {
        sessionHolder.set(XinghuoSession(token = "  tk-2  "))
        server.enqueue(MockResponse().setBody("{}"))
        client.newCall(Request.Builder().url(server.url("/api/login")).build()).execute().use {}
        assertEquals("Bearer tk-2", server.takeRequest().getHeader("Authorization"))
    }
}
