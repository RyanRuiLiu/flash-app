package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.xinghuo.remote.XinghuoApiService
import com.ryanliu.flash.xinghuo.remote.XinghuoJson
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * 截取模式 token 提供者回归测试：测算换发链路、目标机未绑定自动绑定、401 自动重登。
 */
internal class XinghuoWasherPayTokenProviderTest {
    private lateinit var server: MockWebServer
    private lateinit var provider: WasherPayTokenProvider
    private lateinit var fakeRepository: FakeXinghuoRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        fakeRepository = FakeXinghuoRepository()
        provider =
            XinghuoWasherPayTokenProvider(
                repository = fakeRepository,
                remote = buildRemote(),
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun acquire_success_returnsMintedToken() =
        runTest {
            enqueueJson(machineListJson)
            enqueueJson(selectJson)
            enqueueJson(mintJson)

            val result =
                provider.acquirePayToken(
                    "1101169506",
                    "200103230",
                    "1056020976",
                    "3",
                    "南通大学5号机",
                )

            assertTrue(result.isSuccess)
            assertEquals("minted-token", result.getOrNull())
        }

    @Test
    fun acquire_sessionExpired_relogsOnceAndRetries() =
        runTest {
            enqueueJson("""{"code":401,"msg":"登录已失效"}""")
            enqueueJson(machineListJson)
            enqueueJson(selectJson)
            enqueueJson(mintJson)

            val result =
                provider.acquirePayToken(
                    "1101169506",
                    "200103230",
                    "1056020976",
                    "3",
                    "南通大学5号机",
                )

            assertTrue(result.isSuccess)
            assertEquals("minted-token", result.getOrNull())
            assertEquals(1, fakeRepository.reloginCalls)
        }

    @Test
    fun acquire_unboundTarget_autobindsThenSelects() =
        runTest {
            enqueueJson(machineListJson) // 清单只有 5 号，目标 7 号未绑定
            enqueueJson("""{"code":0,"msg":"绑定成功","data":{"id":418}}""")
            enqueueJson(selectJson)
            enqueueJson(mintJson)

            val result =
                provider.acquirePayToken(
                    "1101169508",
                    "200103230",
                    "1056020988",
                    "3",
                    "南通大学7号机",
                )

            assertTrue(result.isSuccess)
            assertEquals("minted-token", result.getOrNull())
            val recorded = server.takeRequest()
            assertEquals("/api/machine/list", recorded.path)
        }

    @Test
    fun acquire_transportFailure_mapsNetworkMessage() =
        runTest {
            server.enqueue(
                MockResponse().setResponseCode(500).setBody("""{"code":-1,"msg":"boom"}"""),
            )
            val result =
                provider.acquirePayToken(
                    "1101169506",
                    "200103230",
                    "1056020976",
                    "3",
                    "南通大学5号机",
                )
            assertEquals("网络异常", result.exceptionOrNull()?.message)
        }

    private fun enqueueJson(body: String) {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(body),
        )
    }

    private val machineListJson =
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":297,"machine_id":"1101169506","shop_id":"200103230"}
        ]}}
        """

    private val selectJson =
        """
        {"code":0,"msg":"ok","data":{"machine_id":"1101169506","shop_id":"200103230",
        "token":"session-token","qr_upload_id":0}}
        """

    private val mintJson =
        """
        {"code":0,"msg":"ok","data":{"token":"minted-token","coupon_applied":true}}
        """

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

    /** 契约假仓库：开关开启、重登即发新 token，记录调用次数。 */
    private class FakeXinghuoRepository : XinghuoRepository {
        var reloginCalls = 0

        override val settings =
            MutableStateFlow(
                XinghuoSettingsState(enabled = true),
            )

        override suspend fun setEnabled(enabled: Boolean) = Unit

        override suspend fun login(
            account: String,
            password: String,
        ): Result<Unit> {
            reloginCalls += 1
            return Result.success(Unit)
        }

        override suspend fun logout() = Unit

        override suspend fun ensureSessionToken(): Result<String> {
            login("account", "password")
            return Result.success("fresh-token")
        }
    }
}
