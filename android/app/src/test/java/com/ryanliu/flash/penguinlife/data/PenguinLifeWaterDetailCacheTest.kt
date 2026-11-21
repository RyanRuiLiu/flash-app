package com.ryanliu.flash.penguinlife.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 饮水详情缓存回归测试：往返、LRU 淘汰、磁盘恢复、损坏忽略。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeWaterDetailCacheTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildCache(): PenguinLifeWaterDetailCache =
        PenguinLifeWaterDetailCache(
            PreferenceDataStoreFactory.create(
                produceFile = { tempFolder.newFile("detail_cache_test.preferences_pb") },
            ),
        )

    private fun detail(orderId: String): kotlinx.serialization.json.JsonObject =
        buildJsonObject { put("orderId", kotlinx.serialization.json.JsonPrimitive(orderId)) }

    @Test
    fun put_get_roundTrip() =
        runTest {
            val cache = buildCache()
            cache.put("o1", detail("o1"))
            assertEquals(detail("o1"), cache.get("o1"))
        }

    @Test
    fun get_missingReturnsNull() =
        runTest {
            assertNull(buildCache().get("absent"))
        }

    @Test
    fun lru_evictsOldestBeyondCapacity() =
        runTest {
            val cache = buildCache()
            repeat(CAPACITY + 2) { index -> cache.put("o$index", detail("o$index")) }
            assertNull(cache.get("o0"))
            assertNull(cache.get("o1"))
            assertEquals(detail("o${CAPACITY + 1}"), cache.get("o${CAPACITY + 1}"))
        }

    @Test
    fun disk_putWritesFile() =
        runTest {
            val file = tempFolder.root.resolve("direct.preferences_pb")
            val cache =
                PenguinLifeWaterDetailCache(
                    PreferenceDataStoreFactory.create(produceFile = { file }),
                )
            cache.put("o1", detail("o1"))
            assertTrue(file.length() > 0)
        }

    @Test
    fun disk_corruptFileEnsureLoadedDoesNotThrow() =
        runTest {
            val file = tempFolder.newFile("detail_cache_corrupt.preferences_pb")
            file.writeText("not-preferences")
            val cache =
                PenguinLifeWaterDetailCache(
                    PreferenceDataStoreFactory.create(produceFile = { file }),
                )
            // 文件损坏按空缓存继续：ensureLoaded 不抛、后续 get 正常返回 null。
            cache.ensureLoaded()
            assertNull(cache.get("o1"))
        }

    @Test
    fun json_detailRoundTripKeepsFields() =
        runTest {
            val original =
                buildJsonObject {
                    put("waterUse", buildJsonObject { put("originalValue", 300) })
                }
            val cache = buildCache()
            cache.put("o1", original)
            // LRU 存的是 JsonObject 原文：取出后嵌套字段可直接解析。
            val restored = cache.get("o1")!!
            assertEquals(
                300,
                restored["waterUse"]
                    ?.let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("originalValue")
                    ?.let { it as? kotlinx.serialization.json.JsonPrimitive }
                    ?.content
                    ?.toInt(),
            )
        }

    private companion object {
        // 引用生产常量：容量调整时测试自动跟随，淘汰断言不静默失效。
        const val CAPACITY = PenguinLifeWaterDetailCache.CAPACITY
    }
}
