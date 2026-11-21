package com.ryanliu.flash.penguinlife.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import timber.log.Timber

/** 饮水订单详情缓存：内存 LRU + 磁盘持久化（跨进程）。 */
class PenguinLifeWaterDetailCache(
    private val dataStore: DataStore<Preferences>,
) {
    private val cacheKey = stringPreferencesKey("water_detail_cache")
    private val cache =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, JsonObject>(0, 0.75f, true) {
                override fun removeEldestEntry(
                    eldest: MutableMap.MutableEntry<String, JsonObject>,
                ): Boolean = size > CAPACITY
            },
        )
    private var loaded = false

    /** 进程启动后首次使用前，从磁盘恢复缓存；文件损坏/读取失败按空缓存继续（不阻塞统计）。 */
    suspend fun ensureLoaded() {
        if (!loaded) {
            val raw =
                try {
                    dataStore.data.first()[cacheKey]
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    Timber.w(error, "饮水详情缓存读取失败，按空缓存继续")
                    null
                }
            raw?.let { persisted -> restore(persisted) }
            loaded = true
        }
    }

    /** 解析磁盘快照并仅填充内存（数据本就在磁盘，无需写回）；整体损坏与单条损坏均忽略。 */
    private fun restore(raw: String) {
        runCatching {
            val persisted =
                Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), raw)
            persisted.forEach { (orderId, json) ->
                runCatching {
                    val detail = Json.parseToJsonElement(json) as? JsonObject ?: return@runCatching
                    synchronized(cache) { cache[orderId] = detail }
                }.onFailure { error -> Timber.w(error, "饮水详情缓存单条恢复失败，忽略") }
            }
        }.onFailure { error -> Timber.w(error, "饮水详情缓存恢复失败，忽略") }
    }

    fun get(orderId: String): JsonObject? = cache[orderId]

    /** 写入内存并写穿磁盘，落盘完成后才返回；落盘失败静默（内存仍有效）。 */
    suspend fun put(
        orderId: String,
        detail: JsonObject,
    ) {
        cache[orderId] = detail
        val snapshot = synchronized(cache) { LinkedHashMap(cache) }
        try {
            dataStore.edit { preferences ->
                preferences[cacheKey] =
                    Json.encodeToString(
                        MapSerializer(String.serializer(), String.serializer()),
                        snapshot.mapValues { it.value.toString() },
                    )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Timber.w(error, "饮水详情缓存落盘失败")
        }
    }

    /** 清空（登出时随会话一并清理），磁盘移除完成后才返回。 */
    suspend fun clear() {
        cache.clear()
        try {
            dataStore.edit { preferences -> preferences.remove(cacheKey) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Timber.w(error, "饮水详情缓存清盘失败")
        }
    }

    internal companion object {
        const val CAPACITY = 64
    }
}
