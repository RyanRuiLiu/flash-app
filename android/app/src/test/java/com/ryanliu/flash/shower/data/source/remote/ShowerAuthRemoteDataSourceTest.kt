package com.ryanliu.flash.shower.data.source.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 账号中心远端数据源回归测试：令牌交换、刷新、账号信息与撤销请求形状。 */
internal class ShowerAuthRemoteDataSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: ShowerAuthRemoteDataSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source =
            ShowerAuthRemoteDataSource(
                client = OkHttpClient(),
                authBaseUrl = server.url("/"),
                apiBaseUrl = server.url("/"),
                ioDispatcher = Dispatchers.IO,
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun exchangeAuthorizationCode_postsCasdoorJsonAndParsesToken() =
        runBlocking {
            server.enqueue(
                MockResponse().setBody(
                    """
                    {
                      "access_token": "access-1",
                      "refresh_token": "refresh-1",
                      "token_type": "Bearer",
                      "expires_in": 3600
                    }
                    """.trimIndent(),
                ),
            )
            val token = source.exchangeAuthorizationCode("code-1", "verifier-1").getOrThrow()
            assertEquals("access-1", token.accessToken)
            assertEquals("refresh-1", token.refreshToken)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/login/oauth/access_token", request.path)
            assertTrue(request.getHeader("Content-Type").orEmpty().startsWith("application/json"))
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals("authorization_code", body["grant_type"]?.jsonPrimitive?.content)
            assertEquals("8eff473bdb7b6de0d59f", body["client_id"]?.jsonPrimitive?.content)
            assertEquals("code-1", body["code"]?.jsonPrimitive?.content)
            assertEquals("verifier-1", body["code_verifier"]?.jsonPrimitive?.content)
            assertEquals(
                "com.ryanliu.flash://oauth2redirect",
                body["redirect_uri"]?.jsonPrimitive?.content,
            )
            assertEquals("https://ntu-shower.ryanliu.cn", body["resource"]?.jsonPrimitive?.content)
        }

    @Test
    fun refreshToken_postsRotateRequest() =
        runBlocking {
            server.enqueue(
                MockResponse().setBody(
                    """{"access_token":"access-2","refresh_token":"refresh-2","token_type":"bearer"}""",
                ),
            )
            val token = source.refreshToken("refresh-1").getOrThrow()
            assertEquals("access-2", token.accessToken)
            assertEquals("refresh-2", token.refreshToken)
            val request = server.takeRequest()
            assertEquals("/api/login/oauth/refresh_token", request.path)
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals("refresh_token", body["grant_type"]?.jsonPrimitive?.content)
            assertEquals("refresh-1", body["refresh_token"]?.jsonPrimitive?.content)
            assertEquals("8eff473bdb7b6de0d59f", body["client_id"]?.jsonPrimitive?.content)
            assertEquals("https://ntu-shower.ryanliu.cn", body["resource"]?.jsonPrimitive?.content)
        }

    @Test
    fun tokenError_returnsFailureWithServerDescription() =
        runBlocking {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setBody(
                        """{"error":"invalid_grant","error_description":"invalid code"}""",
                    ),
            )
            val failure = source.exchangeAuthorizationCode("code-1", "verifier-1")
            assertTrue(failure.isFailure)
            assertEquals("invalid code", failure.exceptionOrNull()?.message)
        }

    @Test
    fun fetchMe_usesBearerAndParsesDisplayName() =
        runBlocking {
            server.enqueue(
                MockResponse().setBody(
                    """
                    {
                      "subject": "sub-1",
                      "subject_type": "user",
                      "username": "ryan",
                      "name": "Ryan",
                      "roles": [],
                      "permissions": [],
                      "device_scope": {"all_devices": true, "device_ids": []},
                      "client_id": "8eff473bdb7b6de0d59f"
                    }
                    """.trimIndent(),
                ),
            )
            val me = source.fetchMe("access-1").getOrThrow()
            assertEquals("sub-1", me.subject)
            assertEquals("ryan", me.username)
            assertEquals("Ryan", me.name)
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/me", request.path)
            assertEquals("Bearer access-1", request.getHeader("Authorization"))
        }

    @Test
    fun revokeRefreshToken_sendsRfc7009QueryParameters() =
        runBlocking {
            server.enqueue(MockResponse().setResponseCode(200))
            source.revokeRefreshToken("refresh-1").getOrThrow()
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/login/oauth/revoke", request.requestUrl?.encodedPath)
            assertEquals("refresh-1", request.requestUrl?.queryParameter("token"))
            assertEquals("refresh_token", request.requestUrl?.queryParameter("token_type_hint"))
            assertEquals("8eff473bdb7b6de0d59f", request.requestUrl?.queryParameter("client_id"))
        }
}
