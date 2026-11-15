package com.ryanliu.flash.penguinlife.data.washer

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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** 洗衣机支付 HTTP 回归测试：支付类型、池会话 token 覆盖与余额支付回执。 */
internal class PenguinLifeWasherOrderRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: PenguinLifeWasherOrderRepositoryImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = PenguinLifeWasherOrderRepositoryImpl(remote = buildRemote())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun payWithBalance_sendsBalancePayTypeAndPoolToken() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"orderId":"o-1","orderNo":"n-1"},"t":1}""",
                ),
            )
            val result = repository.payWithBalance("n-1", payToken = "pool-token")
            assertTrue(result.isSuccess)
            val request = server.takeRequest()
            assertEquals("/pay/unify/pay", request.path)
            assertEquals("pool-token", request.getHeader("Authorization"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("orderNo=n-1"))
            assertTrue(body.contains("payType=2"))
            assertTrue(body.contains("token=pool-token"))
        }

    @Test
    fun payWithBalance_failedOrderId_fails() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"orderId":"-1","orderNo":null},"t":1}""",
                ),
            )
            assertTrue(repository.payWithBalance("n-1").isFailure)
        }

    @Test
    fun prepay_sendsPayTypeAndPoolToken() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"prepayParam":"param-1"},"t":1}""",
                ),
            )
            val payment = repository.prepay("n-1", payType = "13", payToken = "pool-token")
            assertEquals("param-1", payment.getOrNull()?.prepayParam)
            val request = server.takeRequest()
            assertEquals("/pay/unify/prePay", request.path)
            assertEquals("pool-token", request.getHeader("Authorization"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("orderNo=n-1"))
            assertTrue(body.contains("payType=13"))
            assertTrue(body.contains("token=pool-token"))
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
