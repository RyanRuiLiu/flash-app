package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiService
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionHolder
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
 * 账户余额解析回归测试：三字段快照、字段缺失、业务失败。
 */
internal class PenguinLifeBalanceRepositoryTest {
    private lateinit var server: MockWebServer
    private lateinit var repository: PenguinLifeBalanceRepository

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository = PenguinLifeBalanceRepository(remote = buildRemote())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun fetchBalance_parsesThreeFields() =
        runTest {
            val body =
                """
                {"code":0,"data":{"balance":"12.34","tokenCoin":1234,"integral":56},"t":1}
                """.trimIndent()
            server.enqueue(MockResponse().setBody(body))
            val result = repository.fetchBalance()
            assertEquals(
                PenguinLifeBalanceSnapshot(
                    balanceYuan = "12.34",
                    tokenCoinFen = 1234L,
                    integral = 56L,
                ),
                result.getOrNull(),
            )
        }

    @Test
    fun fetchBalance_missingFields_mapToNull() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":0,"msg":"成功","data":{},"t":1}"""))
            val result = repository.fetchBalance()
            assertEquals(
                PenguinLifeBalanceSnapshot(
                    balanceYuan = null,
                    tokenCoinFen = null,
                    integral = null,
                ),
                result.getOrNull(),
            )
        }

    @Test
    fun fetchBalance_businessError_fails() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"code":2,"msg":"请登录"}"""))
            val result = repository.fetchBalance()
            assertTrue(result.isFailure)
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
            sessionHolder = PenguinLifeSessionHolder(),
        )
}
