package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import com.ryanliu.flash.shower.data.source.remote.ShowerHoldAuthTag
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
    private val credentialsHolder = ShowerCredentialsHolder()

    @Before
    fun setUp() {
        credentialsHolder.markHydrated()
        server = MockWebServer()
        server.start()
        client =
            OkHttpClient
                .Builder()
                .addInterceptor(ShowerAuthInterceptor(credentialsHolder))
                .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun intercept_withApikey_setsBearer() {
        credentialsHolder.set(ShowerCredentials(apikey = "key-1"))
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(
                Request.Builder().url(server.url("/api/v1/devices")).build(),
            ).execute()
            .use {}
        assertEquals("Bearer key-1", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun intercept_holdTag_usesHoldApiKey() {
        credentialsHolder.set(
            ShowerCredentials(apikey = "jwt-key", holdApiKey = "hold-key"),
        )
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(
                Request
                    .Builder()
                    .url(server.url("/api/v1/devices"))
                    .tag(ShowerHoldAuthTag::class.java, ShowerHoldAuthTag)
                    .build(),
            ).execute()
            .use {}
        assertEquals("Bearer hold-key", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun intercept_withoutHoldTag_usesApikey() {
        credentialsHolder.set(
            ShowerCredentials(apikey = "jwt-key", holdApiKey = "hold-key"),
        )
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(
                Request.Builder().url(server.url("/api/v1/devices")).build(),
            ).execute()
            .use {}
        assertEquals("Bearer jwt-key", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun intercept_withoutApikey_anonymous() {
        credentialsHolder.set(ShowerCredentials())
        server.enqueue(MockResponse().setBody("{}"))
        client
            .newCall(
                Request.Builder().url(server.url("/api/v1/devices")).build(),
            ).execute()
            .use {}
        assertNull(server.takeRequest().getHeader("Authorization"))
    }
}
