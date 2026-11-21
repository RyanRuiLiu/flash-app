package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiService
import com.ryanliu.flash.penguinlife.remote.PenguinLifeAuthInterceptor
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.PenguinLifeSignCalculator
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** `goods/scan/v2` HTTP 回归：响应弱 schema 解析、品类判定与请求形状。 */
internal class PenguinLifeDeviceRepositoryScanTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: PenguinLifeDeviceRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = PenguinLifeDeviceRepositoryImpl(remote = buildRemote())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchScanV2_waterDevice_decodesUnknownFieldsAndJudgesWater() =
        runTest {
            server.enqueue(MockResponse().setBody(SCAN_V2_WATER_RESPONSE))
            val result = repository.fetchScanV2("NQT", "nqt-uuid")
            val scan = result.getOrThrow()
            assertEquals("1100947370", scan.goodsId)
            assertEquals("04", scan.categoryCode)
            assertEquals("饮水机", scan.categoryName)
            assertTrue(scan.isWaterDispenser)
        }

    @Test
    fun fetchScanV2_washerCategory_isNotWater() =
        runTest {
            server.enqueue(
                MockResponse().setBody(SCAN_V2_WATER_RESPONSE.replace("\"04\"", "\"00\"")),
            )
            val scan = repository.fetchScanV2("NQT", "nqt-uuid").getOrThrow()
            assertFalse(scan.isWaterDispenser)
        }

    @Test
    fun fetchScanV2_businessFailure_fails() =
        runTest {
            server.enqueue(
                MockResponse().setBody("""{"code":1,"msg":"失败","data":null}"""),
            )
            assertTrue(repository.fetchScanV2("NQT", "nqt-uuid").isFailure)
        }

    @Test
    fun fetchScanV2_postsIdFieldAndToken() =
        runTest {
            server.enqueue(MockResponse().setBody(SCAN_V2_WATER_RESPONSE))
            repository.fetchScanV2("IMEI", "862270067104477")
            val request = server.takeRequest()
            assertEquals("/goods/scan/v2", request.path)
            assertEquals("tok", request.getHeader("Authorization"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("IMEI=862270067104477"))
            assertTrue(body.contains("token=tok"))
        }

    private fun buildRemote(): PenguinLifeRemoteDataSource {
        val sessionHolder = PenguinLifeSessionHolder()
        sessionHolder.set(PenguinLifeSession(token = "tok", phone = "138"))
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor(
                    PenguinLifeAuthInterceptor(
                        sessionHolder = sessionHolder,
                        signCalculator = PenguinLifeSignCalculator(),
                        phoneBrand = { "other" },
                    ),
                ).build()
        return PenguinLifeRemoteDataSource(
            api =
                Retrofit
                    .Builder()
                    .baseUrl(server.url("/"))
                    .client(client)
                    .addConverterFactory(
                        PenguinLifeJson.asConverterFactory(
                            "application/json; charset=UTF-8".toMediaType(),
                        ),
                    ).build()
                    .create(PenguinLifeApiService::class.java),
            sessionHolder = sessionHolder,
        )
    }

    private companion object {
        /** `water-openapi.yaml` · scan/v2 · `captureWaterDevice`（全字段，验证弱 schema 忽略未知键）。 */
        const val SCAN_V2_WATER_RESPONSE =
            """
            {
              "code": 0,
              "msg": "成功",
              "data": {
                "id": "1100947370",
                "shopId": 200095773,
                "categoryCode": "04",
                "categoryName": "饮水机",
                "type": "goods",
                "shopCanReserve": false,
                "shopWhitelist": null,
                "mpPositionType": 0,
                "shopType": 1,
                "jumpToAlipayFlag": false,
                "jumpToAlipayFlag2": false,
                "scanJumpType": null,
                "jumpToDevicePageFlag": false,
                "useModel": "share"
              },
              "t": 1786731146067
            }
            """
    }
}
