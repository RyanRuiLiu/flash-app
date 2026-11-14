package com.ryanliu.flash.penguinlife.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** 饮水订单详情缓存：内存 LRU + 磁盘持久化（跨进程）。 */
class PenguinLifeWaterDetailCache(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope,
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

    /** 进程启动后首次使用前，从磁盘恢复缓存。 */
    suspend fun ensureLoaded() {
        if (loaded) {
            return
        }
        loaded = true
        val raw = dataStore.data.first()[cacheKey] ?: return
        runCatching {
            val persisted =
                Json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), raw)
            persisted.forEach { (orderId, json) ->
                runCatching {
                    put(orderId, Json.parseToJsonElement(json) as JsonObject)
                }
            }
        }
    }

    fun get(orderId: String): JsonObject? = cache[orderId]

    /** 写入内存并写穿磁盘；落盘失败静默，不影响刷新。 */
    fun put(
        orderId: String,
        detail: JsonObject,
    ) {
        cache[orderId] = detail
        val snapshot = synchronized(cache) { LinkedHashMap(cache) }
        scope.launch {
            runCatching {
                dataStore.edit { preferences ->
                    preferences[cacheKey] =
                        Json.encodeToString(
                            MapSerializer(String.serializer(), String.serializer()),
                            snapshot.mapValues { it.value.toString() },
                        )
                }
            }
        }
    }

    /** 清空（登出时随会话一并清理）。 */
    fun clear() {
        cache.clear()
        scope.launch {
            runCatching {
                dataStore.edit { preferences -> preferences.remove(cacheKey) }
            }
        }
    }

    private companion object {
        const val CAPACITY = 64
    }
}
