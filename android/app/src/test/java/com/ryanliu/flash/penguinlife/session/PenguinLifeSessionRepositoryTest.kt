package com.ryanliu.flash.penguinlife.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiService
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * 会话仓库回归测试：登录成功/失败、失效清理、token 导入。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeSessionRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var repository: PenguinLifeSessionRepository
    private val sessionHolder = PenguinLifeSessionHolder()
    private lateinit var localStore: PenguinLifeLocalSessionStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val remote = buildRemote()
        localStore = buildLocalStore()
        repository =
            PenguinLifeSessionRepository(
                remote = remote,
                sessionHolder = sessionHolder,
                localStore = localStore,
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun login_success_savesSession() =
        runTest {
            server.enqueue(
                MockResponse().setBody("""{"code":0,"msg":"成功","data":{"token":"tk-1"},"t":1}"""),
            )
            val result = repository.login(PHONE, VERIFY)
            assertTrue(result.isSuccess)
            assertEquals("tk-1", sessionHolder.session.token)
            assertEquals(PHONE, sessionHolder.session.phone)
        }

    @Test
    fun login_blankToken_doesNotPersist() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":{},"t":1}"""))
            val result = repository.login(PHONE, VERIFY)
            assertTrue(result.isFailure)
            assertEquals(PenguinLifeSession(), sessionHolder.session)
        }

    @Test
    fun login_invalidCode_failsWithoutPersisting() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":1001,"msg":"验证码错误"}"""))
            val result = repository.login(PHONE, VERIFY)
            assertTrue(result.isFailure)
            assertEquals(PenguinLifeSession(), sessionHolder.session)
        }

    @Test
    fun probeSession_withoutLocalToken_returnsIdle() =
        runTest {
            assertEquals(PenguinLifeSessionProbeResult.IDLE, repository.probeSession())
        }

    @Test
    fun probeSession_notLoggedIn_clearsSessionAndReturnsInvalid() =
        runTest {
            sessionHolder.set(PenguinLifeSession(token = "expired"))
            server.enqueue(MockResponse().setBody("""{"code":2,"msg":"请登录"}"""))
            assertEquals(PenguinLifeSessionProbeResult.INVALID, repository.probeSession())
            assertEquals(PenguinLifeSession(), sessionHolder.session)
        }

    @Test
    fun probeSession_networkError_keepsLocalSession() =
        runTest {
            sessionHolder.set(PenguinLifeSession(token = "tk-1"))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            assertEquals(PenguinLifeSessionProbeResult.VALID, repository.probeSession())
            assertEquals("tk-1", sessionHolder.session.token)
        }

    @Test
    fun probeSession_valid_returnsValidWithoutClearing() =
        runTest {
            sessionHolder.set(PenguinLifeSession(token = "tk-1"))
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":{},"t":1}"""))
            assertEquals(PenguinLifeSessionProbeResult.VALID, repository.probeSession())
            assertEquals("tk-1", sessionHolder.session.token)
        }

    @Test
    fun logout_clearsSessionLocally() =
        runTest {
            localStore.saveSession(PenguinLifeSession(token = "tk-1", phone = PHONE))
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功"}"""))
            repository.logout()
            assertEquals(PenguinLifeSession(), sessionHolder.session)
        }

    @Test
    fun logout_noToken_skipsNetwork() =
        runTest {
            repository.logout()
            assertEquals(0, server.requestCount)
        }

    @Test
    fun importSession_success_savesToken() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":{},"t":1}"""))
            val result = repository.importSession("imported-token")
            assertTrue(result.isSuccess)
            assertEquals("imported-token", sessionHolder.session.token)
        }

    @Test
    fun importSession_failure_doesNotPersist() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":2,"msg":"请登录"}"""))
            val result = repository.importSession("bad-token")
            assertTrue(result.isFailure)
            assertEquals(PenguinLifeSession(), sessionHolder.session)
        }

    private fun buildRemote(): PenguinLifeRemoteDataSource =
        PenguinLifeRemoteDataSource(
            api =
                Retrofit
                    .Builder()
                    .baseUrl(server.url("/"))
                    .client(OkHttpClient())
                    .addConverterFactory(
                        PenguinLifeJson.asConverterFactory(
                            "application/json; charset=UTF-8".toMediaType(),
                        ),
                    ).build()
                    .create(PenguinLifeApiService::class.java),
            sessionHolder = sessionHolder,
        )

    private fun buildLocalStore(): PenguinLifeLocalSessionStore =
        PenguinLifeLocalSessionStore(
            dataStore = buildDataStore(),
            sessionHolder = sessionHolder,
            secretCipher = FakePenguinLifeSecretCipher(),
        )

    private fun buildDataStore(): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = {
                tempFolder.newFile("session_test.preferences_pb")
            },
        )

    private companion object {
        const val PHONE = "13800000000"
        const val VERIFY = "1234"
    }
}
