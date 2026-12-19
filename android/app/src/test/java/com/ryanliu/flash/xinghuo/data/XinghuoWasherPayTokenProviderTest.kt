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
 * 截取模式 token 提供者回归测试：NQT/IMEI 绑定形态选取、目标机未绑定或绑定形态
 * 不可用时 IMEI 自动绑定、缺 IMEI 失败、401 自动重登。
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
    fun acquire_nqtBoundEntry_returnsSessionToken() =
        runTest {
            enqueueJson(machineListNqtJson)
            enqueueJson(selectJson)

            val result = acquire(goodsId = GOODS_ID_5, imei = IMEI_5)

            assertTrue(result.isSuccess)
            assertEquals("session-token", result.getOrNull())
        }

    @Test
    fun acquire_imeiBoundEntry_returnsSessionToken() =
        runTest {
            enqueueJson(machineListImeiJson)
            enqueueJson(selectJson)

            val result = acquire(goodsId = GOODS_ID_1, imei = null)

            assertTrue(result.isSuccess)
            assertEquals("session-token", result.getOrNull())
        }

    @Test
    fun acquire_sessionExpired_relogsOnceAndRetries() =
        runTest {
            enqueueJson(machineListNqtJson)
            enqueueJson("""{"code":401,"msg":"登录已失效"}""")
            enqueueJson(selectJson)

            val result = acquire(goodsId = GOODS_ID_5, imei = IMEI_5)

            assertTrue(result.isSuccess)
            assertEquals("session-token", result.getOrNull())
            assertEquals(1, fakeRepository.reloginCalls)
        }

    @Test
    fun acquire_malformedListItem_skipsBadEntryAndFindsTarget() =
        runTest {
            enqueueJson(
                """
                {"code":0,"msg":"ok","data":{"list":[
                    {"machine_id":"broken-entry","code_type":"NQT"},
                    {"id":297,"machine_id":"$GOODS_ID_5","shop_id":"$ORG_ID",
                    "code_type":"NQT","code_value":"uuid-5"}
                ]}}
                """.trimIndent(),
            )
            enqueueJson(selectJson)

            val result = acquire(goodsId = GOODS_ID_5, imei = IMEI_5)

            assertTrue("cause=${result.exceptionOrNull()}", result.isSuccess)
            assertEquals("session-token", result.getOrNull())
        }

    @Test
    fun acquire_unboundTarget_autoBindsWithImeiAndSelects() =
        runTest {
            enqueueJson(machineListWithoutTargetJson)
            enqueueJson(bindJson)
            enqueueJson(selectJson)

            val result = acquire(goodsId = GOODS_ID_7, imei = IMEI_7)

            assertTrue(result.isSuccess)
            assertEquals("session-token", result.getOrNull())
            val listRequest = server.takeRequest()
            val bindRequest = server.takeRequest()
            val selectRequest = server.takeRequest()
            assertEquals("/api/machine/list", listRequest.path)
            assertEquals("/api/machine/bind", bindRequest.path)
            assertEquals("/api/machine/select", selectRequest.path)
            val bindBody = bindRequest.body.readUtf8()
            assertTrue(bindBody.contains(""" "machine_id":"$GOODS_ID_7" """.trim()))
            assertTrue(bindBody.contains(""" "code_type":"IMEI" """.trim()))
            assertTrue(bindBody.contains(""" "code_value":"$IMEI_7" """.trim()))
            assertTrue(bindBody.contains(""" "shop_id":"$ORG_ID" """.trim()))
        }

    @Test
    fun acquire_codelessBinding_autoBindsToUpdate() =
        runTest {
            enqueueJson(machineListCodelessJson)
            enqueueJson(bindJson)
            enqueueJson(selectJson)

            val result = acquire(goodsId = GOODS_ID_7, imei = IMEI_7)

            assertTrue(result.isSuccess)
            assertEquals("session-token", result.getOrNull())
        }

    @Test
    fun acquire_unboundTargetWithoutImei_failsAfterList() =
        runTest {
            enqueueJson(machineListWithoutTargetJson)

            val result = acquire(goodsId = GOODS_ID_7, imei = null)

            assertTrue(result.isFailure)
            assertEquals(
                "设备信息缺少 IMEI，无法自动绑定星火助手",
                result.exceptionOrNull()?.message,
            )
            assertEquals(1, server.requestCount)
        }

    @Test
    fun acquire_blankSessionToken_failsWithRetryMessage() =
        runTest {
            enqueueJson(machineListNqtJson)
            enqueueJson(selectJsonWithBlankToken)

            val result = acquire(goodsId = GOODS_ID_5, imei = IMEI_5)

            assertTrue(result.isFailure)
            assertEquals("获取洗衣会话失败，请重试", result.exceptionOrNull()?.message)
            // 清单+选择 2 次请求，不重试。
            assertEquals(2, server.requestCount)
        }

    @Test
    fun acquire_transportFailure_mapsNetworkMessage() =
        runTest {
            server.enqueue(
                MockResponse().setResponseCode(500).setBody("""{"code":-1,"msg":"boom"}"""),
            )
            val result = acquire(goodsId = GOODS_ID_5, imei = IMEI_5)
            assertEquals("网络异常，请稍后重试", result.exceptionOrNull()?.message)
        }

    private suspend fun acquire(
        goodsId: String,
        imei: String?,
    ): Result<String> =
        provider
            .prepareTokenSource(
                goodsId = goodsId,
                imei = imei,
                orgId = ORG_ID,
                deviceName = DEVICE_NAME,
            ).fold(
                onSuccess = { source -> source.acquireToken() },
                onFailure = { error -> Result.failure(error) },
            )

    private fun enqueueJson(body: String) {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(body),
        )
    }

    private val machineListNqtJson =
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":297,"machine_id":"$GOODS_ID_5","shop_id":"$ORG_ID",
            "code_type":"NQT","code_value":"uuid-5"}
        ]}}
        """

    private val machineListImeiJson =
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":442,"machine_id":"$GOODS_ID_1","shop_id":"$ORG_ID",
            "code_type":"IMEI","code_value":"$IMEI_1"}
        ]}}
        """

    private val machineListWithoutTargetJson =
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":297,"machine_id":"$GOODS_ID_5","shop_id":"$ORG_ID",
            "code_type":"NQT","code_value":"uuid-5"}
        ]}}
        """

    private val machineListCodelessJson =
        """
        {"code":0,"msg":"ok","data":{"list":[
            {"id":418,"machine_id":"$GOODS_ID_7","shop_id":"$ORG_ID",
            "code_type":"","code_value":"$GOODS_ID_7"}
        ]}}
        """

    private val selectJsonWithBlankToken =
        """
        {"code":0,"msg":"ok","data":{"machine_id":"$GOODS_ID_5","shop_id":"$ORG_ID",
        "token":"","qr_upload_id":0}}
        """

    private val bindJson =
        """
        {"code":0,"msg":"绑定成功","data":{"id":453}}
        """

    private val selectJson =
        """
        {"code":0,"msg":"ok","data":{"machine_id":"$GOODS_ID_5","shop_id":"$ORG_ID",
        "token":"session-token","qr_upload_id":0}}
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

        override suspend fun refreshSessionToken(): Result<String> {
            login("account", "password")
            return Result.success("fresh-token")
        }
    }

    private companion object {
        const val GOODS_ID_1 = "1101169502"
        const val GOODS_ID_5 = "1101169506"
        const val GOODS_ID_7 = "1101169508"
        const val IMEI_1 = "862270067234860"
        const val IMEI_5 = "862270069481261"
        const val IMEI_7 = "862270068738075"
        const val ORG_ID = "200103230"
        const val DEVICE_NAME = "洗衣机7号机"
    }
}
