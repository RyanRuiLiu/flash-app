package com.ryanliu.flash.shower.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ryanliu.flash.core.security.PassThroughCipher
import com.ryanliu.flash.shower.data.source.local.ShowerAuthLocalDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerAuthRemoteDataSource
import com.ryanliu.flash.shower.data.source.remote.ShowerPkce
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 账号认证仓库回归测试：PKCE 授权地址、回跳交换、刷新轮换与退出登录。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class ShowerAuthRepositoryImplTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var localDataSource: ShowerAuthLocalDataSource
    private lateinit var repository: ShowerAuthRepositoryImpl
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val holder = ShowerAuthSessionHolder()
        localDataSource =
            ShowerAuthLocalDataSource(
                dataStore =
                    PreferenceDataStoreFactory.create(
                        produceFile = { tempFolder.newFile("auth_test.preferences_pb") },
                    ),
                sessionHolder = holder,
                secretCipher = PassThroughCipher(),
            )
        repository =
            ShowerAuthRepositoryImpl(
                localDataSource = localDataSource,
                remoteDataSource =
                    ShowerAuthRemoteDataSource(
                        client = OkHttpClient(),
                        authBaseUrl = server.url("/"),
                        apiBaseUrl = server.url("/"),
                        ioDispatcher = Dispatchers.IO,
                    ),
                scope = scope,
            )
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun beginAuthorization_buildsPkceAuthorizationUrl() {
        val url = repository.beginAuthorization().getOrThrow().toHttpUrl()
        assertEquals("/login/oauth/authorize", url.encodedPath)
        assertEquals("code", url.queryParameter("response_type"))
        assertEquals("8eff473bdb7b6de0d59f", url.queryParameter("client_id"))
        assertEquals("com.ryanliu.flash:/oauth2redirect", url.queryParameter("redirect_uri"))
        assertEquals("openid profile", url.queryParameter("scope"))
        assertEquals("https://ntu-shower.ryanliu.cn", url.queryParameter("resource"))
        assertEquals("S256", url.queryParameter("code_challenge_method"))
        assertFalse(url.queryParameterNames.contains("client_secret"))
        assertNotNull(url.queryParameter("state"))
        assertNotNull(url.queryParameter("code_challenge"))
        assertTrue(url.queryParameter("code_challenge").orEmpty().isNotBlank())
    }

    @Test
    fun authorizationRedirect_exchangesCodeAndPersistsSession() =
        runBlocking {
            val authorizationUrl = repository.beginAuthorization().getOrThrow().toHttpUrl()
            val state = authorizationUrl.queryParameter("state").orEmpty()
            val challenge = authorizationUrl.queryParameter("code_challenge").orEmpty()
            server.enqueue(
                MockResponse().setBody(
                    """{"access_token":"access-1","refresh_token":"refresh-1","token_type":"Bearer"}""",
                ),
            )
            server.enqueue(
                MockResponse().setBody(
                    """
                    {
                      "subject": "sub-1",
                      "username": "ryan",
                      "name": "Ryan",
                      "roles": [],
                      "permissions": [],
                      "device_scope": {"all_devices": true, "device_ids": []}
                    }
                    """.trimIndent(),
                ),
            )
            val message =
                async(
                    start = CoroutineStart.UNDISPATCHED,
                ) { withTimeout(5_000) { repository.messages.first() } }

            repository.handleAuthorizationRedirect(
                "com.ryanliu.flash:/oauth2redirect" +
                    "?code=code-1&state=$state&iss=https%3A%2F%2Fauth.ryanliu.cn",
            )
            val session = withTimeout(5_000) { repository.session.first { it.isLoggedIn } }
            assertEquals("access-1", session.accessToken)
            assertEquals("refresh-1", session.refreshToken)
            assertEquals("sub-1", session.subject)
            assertEquals("ryan", session.username)
            assertEquals("Ryan", session.name)
            assertEquals("登录成功", message.await())

            val tokenRequest = server.takeRequest()
            assertEquals("/api/login/oauth/access_token", tokenRequest.path)
            val tokenForm = formParameters(tokenRequest)
            val verifier = tokenForm["code_verifier"].orEmpty()
            assertEquals(challenge, ShowerPkce.challenge(verifier))
            assertEquals("com.ryanliu.flash:/oauth2redirect", tokenForm["redirect_uri"])
            val meRequest = server.takeRequest()
            assertEquals("/api/v1/auth/me", meRequest.path)
            assertEquals("Bearer access-1", meRequest.getHeader("Authorization"))
        }

    @Test
    fun authorizationRedirect_stateMismatch_rejectedWithoutNetwork() =
        runBlocking {
            repository.beginAuthorization().getOrThrow()
            val message =
                async(
                    start = CoroutineStart.UNDISPATCHED,
                ) { withTimeout(5_000) { repository.messages.first() } }

            repository.handleAuthorizationRedirect(
                "com.ryanliu.flash:/oauth2redirect" +
                    "?code=code-1&state=wrong-state&iss=https%3A%2F%2Fauth.ryanliu.cn",
            )

            assertEquals("登录请求已失效，请重新登录", message.await())
            assertEquals(0, server.requestCount)
            assertFalse(repository.session.value.isLoggedIn)
        }

    @Test
    fun authorizationRedirect_issuerMismatch_rejectedWithoutNetwork() =
        runBlocking {
            val authorizationUrl = repository.beginAuthorization().getOrThrow().toHttpUrl()
            val state = authorizationUrl.queryParameter("state").orEmpty()
            val message =
                async(
                    start = CoroutineStart.UNDISPATCHED,
                ) { withTimeout(5_000) { repository.messages.first() } }

            repository.handleAuthorizationRedirect(
                "com.ryanliu.flash:/oauth2redirect" +
                    "?code=code-1&state=$state&iss=https%3A%2F%2Fevil.example",
            )

            assertEquals("登录失败，请重试", message.await())
            assertEquals(0, server.requestCount)
            assertFalse(repository.session.value.isLoggedIn)
        }

    @Test
    fun authorizationRedirect_unregisteredRedirectUri_ignored() =
        runBlocking {
            repository.beginAuthorization().getOrThrow()
            repository.handleAuthorizationRedirect(
                "com.ryanliu.flash://oauth2redirect?code=code-1&state=state&iss=https%3A%2F%2Fauth.ryanliu.cn",
            )
            assertEquals(0, server.requestCount)
        }

    @Test
    fun authorizationRedirect_error_emitsFailureMessage() =
        runBlocking {
            repository.beginAuthorization().getOrThrow()
            val message =
                async(
                    start = CoroutineStart.UNDISPATCHED,
                ) { withTimeout(5_000) { repository.messages.first() } }

            repository.handleAuthorizationRedirect(
                "com.ryanliu.flash:/oauth2redirect" +
                    "?error=access_denied&iss=https%3A%2F%2Fauth.ryanliu.cn",
            )

            assertEquals("登录失败，请重试", message.await())
            assertEquals(0, server.requestCount)
        }

    @Test
    fun refreshSession_rotatesTokensAndKeepsProfile() =
        runBlocking {
            localDataSource.saveSession(
                ShowerAuthSession(
                    accessToken = "old-access",
                    refreshToken = "old-refresh",
                    username = "ryan",
                    name = "Ryan",
                ),
            )
            server.enqueue(
                MockResponse().setBody(
                    """{"access_token":"new-access","refresh_token":"new-refresh","token_type":"Bearer"}""",
                ),
            )

            val refreshed = repository.refreshSession("old-access")

            assertNotNull(refreshed)
            assertEquals("new-access", refreshed?.accessToken)
            assertEquals("new-refresh", refreshed?.refreshToken)
            assertEquals("Ryan", refreshed?.name)
            assertEquals("new-access", repository.session.value.accessToken)
            val request = server.takeRequest()
            assertEquals("/api/login/oauth/access_token", request.path)
            val form = formParameters(request)
            assertEquals("refresh_token", form["grant_type"])
            assertEquals("old-refresh", form["refresh_token"])
        }

    @Test
    fun refreshSession_staleFailedToken_returnsCurrentWithoutNetwork() =
        runBlocking {
            localDataSource.saveSession(
                ShowerAuthSession(
                    accessToken = "newer-access",
                    refreshToken = "newer-refresh",
                    username = "ryan",
                    name = "Ryan",
                ),
            )

            val refreshed = repository.refreshSession("older-access")

            assertEquals("newer-access", refreshed?.accessToken)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun refreshSession_failureClearsSessionAndEmitsExpiredMessage() =
        runBlocking {
            localDataSource.saveSession(
                ShowerAuthSession(
                    accessToken = "old-access",
                    refreshToken = "old-refresh",
                    username = "ryan",
                    name = "Ryan",
                ),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setBody(
                        """{"error":"invalid_grant","error_description":"refresh token expired"}""",
                    ),
            )
            val message =
                async(
                    start = CoroutineStart.UNDISPATCHED,
                ) { withTimeout(5_000) { repository.messages.first() } }

            val refreshed = repository.refreshSession("old-access")

            assertNull(refreshed)
            assertEquals("登录已失效，请重新登录", message.await())
            assertFalse(repository.session.value.isLoggedIn)
        }

    @Test
    fun refreshSession_transportFailureKeepsSession() =
        runBlocking {
            localDataSource.saveSession(
                ShowerAuthSession(
                    accessToken = "access-1",
                    refreshToken = "refresh-1",
                    username = "ryan",
                    name = "Ryan",
                ),
            )
            server.enqueue(MockResponse().setResponseCode(503))

            val refreshed = repository.refreshSession("access-1")

            assertNull(refreshed)
            assertTrue(repository.session.value.isLoggedIn)
            assertEquals("access-1", repository.session.value.accessToken)
        }

    @Test
    fun logout_clearsLocalSessionAndRevokesRefreshToken() =
        runBlocking {
            localDataSource.saveSession(
                ShowerAuthSession(
                    accessToken = "access-1",
                    refreshToken = "refresh-1",
                    username = "ryan",
                    name = "Ryan",
                ),
            )
            server.enqueue(MockResponse().setResponseCode(200))

            repository.logout()

            assertFalse(repository.session.value.isLoggedIn)
            val request = server.takeRequest(5, TimeUnit.SECONDS)
            assertNotNull(request)
            assertEquals("/api/login/oauth/revoke", request?.requestUrl?.encodedPath)
            assertNull(request?.requestUrl?.queryParameter("token"))
            val form = formParameters(requireNotNull(request))
            assertEquals("refresh-1", form["token"])
            assertEquals("refresh_token", form["token_type_hint"])
            assertEquals("8eff473bdb7b6de0d59f", form["client_id"])
        }

    private fun formParameters(request: RecordedRequest): Map<String, String> {
        val encoded = request.body.readUtf8()
        val url = "https://example.invalid/?$encoded".toHttpUrl()
        return url.queryParameterNames.associateWith { name -> url.queryParameter(name).orEmpty() }
    }
}
