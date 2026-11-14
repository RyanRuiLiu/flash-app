package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiService
import com.ryanliu.flash.penguinlife.remote.PenguinLifeAuthInterceptor
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeOrderRisk
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.PenguinLifeSignCalculator
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionHolder
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** 开停水 HTTP 回归测试：unlock 请求体与风控头、回执解析、空 data 语义。 */
internal class PenguinLifeWaterSyncRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: PenguinLifeWaterSyncRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository =
            PenguinLifeWaterSyncRepository(
                remote = buildRemote(),
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun unlock_sendsBodyAndRiskHeaders() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"msgId":"m-1","orderNo":"o-1"},"t":1}""",
                ),
            )
            val result =
                repository.unlock(
                    PenguinLifeWaterUnlockRequest(
                        skuId = "sku-1",
                        imei = "imei-1",
                        lat = 32.0,
                        lng = 120.0,
                        promotionsJson = """[{"promotionType":"-6"}]""",
                    ),
                )
            assertEquals("m-1", result.getOrNull()?.msgId)
            assertEquals("o-1", result.getOrNull()?.orderNo)
            val request = server.takeRequest()
            val body = request.body.readUtf8()
            assertTrue(body.contains("skuId=sku-1"))
            assertTrue(body.contains("promotions="))
            assertEquals("imei-1", request.getHeader("imei"))
            assertEquals("04", request.getHeader("categoryCode"))
            assertEquals("32.0", request.getHeader("lat"))
            assertEquals("120.0", request.getHeader("lng"))
            assertTrue(!request.getHeader("orderRiskSign").isNullOrEmpty())
        }

    @Test
    fun unlock_missingData_fails() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","t":1}"""))
            val result =
                repository.unlock(
                    PenguinLifeWaterUnlockRequest(
                        skuId = "sku-1",
                        imei = "imei-1",
                        lat = 0.0,
                        lng = 0.0,
                        promotionsJson = "[]",
                    ),
                )
            assertTrue(result.isFailure)
        }

    @Test
    fun msgSync_nullData_returnsNull() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":null,"t":1}"""))
            assertNull(repository.msgSync("m-1").getOrNull())
        }

    @Test
    fun waterSync_parsesSnapshot() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"status":3,"workStatus":1,"amount":0.05,"identify":"o-9"},"t":1}""",
                ),
            )
            val snapshot = repository.waterSync("sku-1").getOrNull()
            assertEquals(3, snapshot?.status)
            assertEquals("0.05", snapshot?.amount)
            assertEquals("o-9", snapshot?.identify)
        }

    @Test
    fun preSyncWater_nullData_fails() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":null,"t":1}"""))
            assertTrue(repository.preSyncWater("sku-1").isFailure)
        }

    @Test
    fun endWater_success() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":true,"t":1}"""))
            assertTrue(repository.endWater("goods-1").isSuccess)
            assertTrue(
                server
                    .takeRequest()
                    .body
                    .readUtf8()
                    .contains("goodsId=goods-1"),
            )
        }

    private fun buildRemote(): PenguinLifeRemoteDataSource {
        val sessionHolder = PenguinLifeSessionHolder()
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
}
