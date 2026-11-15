package com.ryanliu.flash.xinghuo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.xinghuo.core.XinghuoSessionHolder
import com.ryanliu.flash.xinghuo.data.source.local.XinghuoLocalDataSource
import com.ryanliu.flash.xinghuo.remote.XinghuoApiService
import com.ryanliu.flash.xinghuo.remote.XinghuoJson
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
 * 星火助手仓库回归测试：登录路径与信封解析、业务失败文案、会话持久化。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class XinghuoRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var repository: XinghuoRepository
    private val sessionHolder = XinghuoSessionHolder()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository =
            XinghuoRepositoryImpl(
                local =
                    XinghuoLocalDataSource(
                        dataStore = buildDataStore(),
                        sessionHolder = sessionHolder,
                        secretCipher = FakeXinghuoSecretCipher(),
                    ),
                remote = buildRemote(),
                sessionHolder = sessionHolder,
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun login_success_persistsSessionAndRequestsApiPath() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"token":"tk-1","account":"a1"}}""",
                ),
            )
            val result = repository.login(" a1 ", "pw")
            assertTrue("cause=${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("/api/login", server.takeRequest().path)
            assertEquals("tk-1", sessionHolder.session.token)
            assertEquals("a1", sessionHolder.session.account)
        }

    @Test
    fun login_businessFailure_carriesServerMessage() =
        runTest {
            server.enqueue(
                MockResponse().setBody("""{"code":1,"msg":"账号或密码错误","data":null}"""),
            )
            val result = repository.login("a1", "pw")
            assertTrue(result.isFailure)
            assertEquals("账号或密码错误", result.exceptionOrNull()?.message)
        }

    @Test
    fun login_blankToken_doesNotPersist() =
        runTest {
            server.enqueue(
                MockResponse().setBody("""{"code":0,"msg":"成功","data":{}}"""),
            )
            val result = repository.login("a1", "pw")
            assertTrue(result.isFailure)
            assertEquals("登录失败，请重试", result.exceptionOrNull()?.message)
            assertTrue(!sessionHolder.session.isLoggedIn)
        }

    private fun buildRemote(): XinghuoRemoteDataSource =
        XinghuoRemoteDataSource(
            Retrofit
                .Builder()
                .baseUrl(server.url("/"))
                .client(OkHttpClient())
                .addConverterFactory(
                    XinghuoJson.asConverterFactory("application/json; charset=UTF-8".toMediaType()),
                ).build()
                .create(XinghuoApiService::class.java),
        )

    private fun buildDataStore(): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = {
                tempFolder.newFile("xinghuo_test.preferences_pb")
            },
        )
}

/** 测试假加解密器：直通不做变换。 */
private class FakeXinghuoSecretCipher : FlashSecretCipher {
    override fun encrypt(plaintext: String): String = "enc:$plaintext"

    override fun decrypt(ciphertext: String): String = ciphertext.removePrefix("enc:")
}
