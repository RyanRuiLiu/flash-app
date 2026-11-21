package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiService
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
 * 饮水订单分页回归测试：短页停止、跨页 earliest 越窗停止与翻页聚合。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeWaterPaginationTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var repository: PenguinLifeWaterRepository
    private val boundaries = PenguinLifeWaterDayBoundaries(ZoneId.systemDefault())
    private val createTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        repository =
            PenguinLifeWaterRepository(
                remote = buildRemote(),
                detailCache = buildDetailCache(),
            )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun refresh_shortPageStopsAndAggregates() =
        runTest {
            // 第 1 页即短页（2 条，均在近 7 天窗口内）：停止翻页并聚合两条订单。
            server.enqueue(page(listOf(order("o1", hoursAgo = 2), order("o2", hoursAgo = 3))))
            enqueueDetails(2)
            val orders = repository.refreshWaterOrders().getOrThrow().orders
            assertEquals(2, orders.size)
            assertEquals(600L, orders.sumOf { it.volumeMl })
            assertEquals(0, orders.sumOf { it.amountYuan }.compareTo(java.math.BigDecimal("1.00")))
            // 列表请求 1 次 + 详情请求 2 次。
            assertEquals(3, server.requestCount)
        }

    @Test
    fun refresh_fullPageThenEarliestOutsideWindowStops() =
        runTest {
            // 第 1 页 30 条全部在窗口内（earliest 未越窗 → 翻页）；
            // 第 2 页 2 条在 8 天前（短页停止）。窗口内候选仅第 1 页的 30 条。
            val firstPage = (1..30).map { index -> order("a$index", hoursAgo = index.toLong() + 1) }
            server.enqueue(page(firstPage))
            server.enqueue(
                page(listOf(order("old1", daysAgo = 8), order("old2", daysAgo = 8, hoursAgo = 5))),
            )
            enqueueDetails(30)
            val orders = repository.refreshWaterOrders().getOrThrow().orders
            assertEquals(30, orders.size)
            // 列表请求 2 次 + 详情请求 30 次。
            assertEquals(32, server.requestCount)
        }

    @Test
    fun refresh_detailFailureFailsWholeRefresh() =
        runTest {
            server.enqueue(page(listOf(order("o1", hoursAgo = 1))))
            server.enqueue(MockResponse().setBody("""{"code":2,"msg":"请登录"}"""))
            assertTrue(repository.refreshWaterOrders().isFailure)
        }

    private fun order(
        id: String,
        daysAgo: Long = 0,
        hoursAgo: Long = 0,
    ): JsonObject =
        buildJsonObject {
            val createTime = boundaries.tomorrowStart.minusDays(daysAgo).minusHours(hoursAgo)
            put("id", JsonPrimitive(id))
            put("createTime", JsonPrimitive(createTimeFormat.format(createTime)))
            put(
                "tradeOrderItem",
                buildJsonArray {
                    add(buildJsonObject { put("goodsId", JsonPrimitive("1100953319")) })
                },
            )
        }

    private fun page(items: List<JsonObject>): MockResponse {
        val data = buildJsonObject { put("items", JsonArray(items)) }
        return MockResponse().setBody("""{"code":0,"msg":"成功","data":$data,"t":1}""")
    }

    private fun enqueueDetails(count: Int) {
        repeat(count) {
            server.enqueue(
                MockResponse().setBody(
                    """{"code":0,"msg":"成功","data":{"waterUse":{"originalValue":300},"payPrice":"0.50"},"t":1}""",
                ),
            )
        }
    }

    private fun buildDetailCache(): PenguinLifeWaterDetailCache =
        PenguinLifeWaterDetailCache(
            androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                produceFile = { tempFolder.newFile("water_page_test.preferences_pb") },
            ),
        )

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
