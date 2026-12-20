package com.ryanliu.flash.penguinlife.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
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

    private fun createScopedCache(file: File): Pair<PenguinLifeWaterDetailCache, CoroutineScope> {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        val cache =
            PenguinLifeWaterDetailCache(
                PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }),
            )
        return cache to scope
    }

    private suspend fun CoroutineScope.closeDataStore() {
        coroutineContext[Job]?.cancelAndJoin()
    }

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
    fun disk_flushWritesFile() =
        runTest {
            val file = tempFolder.root.resolve("direct.preferences_pb")
            val cache =
                PenguinLifeWaterDetailCache(
                    PreferenceDataStoreFactory.create(produceFile = { file }),
                )
            cache.put("o1", detail("o1"))
            cache.flush()
            assertTrue(file.length() > 0)
        }

    @Test
    fun disk_batchFlushRestoresAllEntriesInNewInstance() =
        runTest {
            val file = tempFolder.root.resolve("batch.preferences_pb")
            val (writer, writerScope) = createScopedCache(file)
            writer.ensureLoaded()
            writer.put("o1", detail("o1"))
            writer.put("o2", detail("o2"))
            writer.flush()
            writerScope.closeDataStore()
            val (reader, readerScope) = createScopedCache(file)
            try {
                reader.ensureLoaded()
                assertEquals(detail("o1"), reader.get("o1"))
                assertEquals(detail("o2"), reader.get("o2"))
            } finally {
                readerScope.closeDataStore()
            }
        }

    @Test
    fun disk_clearRemovesPersistedEntries() =
        runTest {
            val file = tempFolder.root.resolve("clear.preferences_pb")
            val (cache, cacheScope) = createScopedCache(file)
            cache.ensureLoaded()
            cache.put("o1", detail("o1"))
            cache.flush()
            cache.clear()
            cacheScope.closeDataStore()
            val (reader, readerScope) = createScopedCache(file)
            try {
                reader.ensureLoaded()
                assertNull(reader.get("o1"))
            } finally {
                readerScope.closeDataStore()
            }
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
