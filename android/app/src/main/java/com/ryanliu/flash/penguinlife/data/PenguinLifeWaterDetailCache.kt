package com.ryanliu.flash.penguinlife.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ryanliu.flash.core.logging.OperationTrace
import java.io.IOException
import java.util.Collections
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWaterDetailCache")

/**
 * 饮水订单详情缓存：内存 LRU 即时生效，磁盘按 [flush] 批量合并写入。
 *
 * 详情补全路径逐条 [put] 只更新内存；整轮刷新结束后统一 [flush] 一次，
 * 避免每次写入都序列化全量快照造成写放大。
 */
class PenguinLifeWaterDetailCache(
    private val dataStore: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val loadMutex = Mutex()
    private val flushMutex = Mutex()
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

    /** 内存变更版本：每次 [put] 递增，供 [flush] 判断是否有未落盘变更。 */
    private var dirtyVersion = 0L

    /** 已成功落盘的变更版本，仅在 [flushMutex] 内读写。 */
    private var persistedVersion = 0L

    /** 本轮尚未成功落盘的订单写入记录；落盘成功后逐条记录。 */
    private val pendingOrderIds = ArrayList<String>()

    /** 进程启动后首次使用前，从磁盘恢复缓存；文件损坏/读取失败按空缓存继续（不阻塞统计）。 */
    suspend fun ensureLoaded() {
        if (loaded) {
            return
        }
        loadMutex.withLock {
            if (loaded) {
                return
            }
            withContext(ioDispatcher) {
                val raw =
                    try {
                        dataStore.data.first()[cacheKey]
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: IOException) {
                        OperationTrace.event(
                            logger = log,
                            action = "storage-read",
                            category = "database",
                            outcome = "failure",
                            message = "water detail cache read failed, using empty cache",
                            error,
                        )
                        null
                    }
                raw?.let { persisted -> restore(persisted) }
                loaded = true
                OperationTrace.event(
                    logger = log,
                    action = "storage-read",
                    category = "database",
                    outcome = "success",
                    message = "water detail cache loaded entries={}",
                    cache.size,
                )
            }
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
                }.onFailure { error ->
                    OperationTrace.subEvent(
                        log,
                        "storage-corrupt",
                        "failure",
                        "water detail cache entry corrupt orderId={}: {}",
                        orderId,
                        error.message,
                    )
                }
            }
        }.onFailure { error ->
            OperationTrace.subEvent(
                log,
                "storage-corrupt",
                "failure",
                "water detail cache restore failed: {}",
                error.message,
            )
        }
    }

    fun get(orderId: String): JsonObject? = cache[orderId]

    /** 写入内存并标记待落盘；不阻塞调用方，由 [flush] 合并持久化。 */
    fun put(
        orderId: String,
        detail: JsonObject,
    ) {
        synchronized(cache) {
            cache[orderId] = detail
            dirtyVersion += 1
            pendingOrderIds.add(orderId)
        }
    }

    /** 将当前内存快照合并落盘一次；无变更时直接返回，失败静默（内存仍有效）。 */
    suspend fun flush() {
        flushMutex.withLock {
            withContext(ioDispatcher) {
                val targetVersion: Long
                val snapshot: LinkedHashMap<String, JsonObject>
                val storedOrderIds: List<String>
                synchronized(cache) {
                    if (dirtyVersion == persistedVersion) {
                        return@withContext
                    }
                    targetVersion = dirtyVersion
                    snapshot = LinkedHashMap(cache)
                    storedOrderIds = pendingOrderIds.toList()
                    pendingOrderIds.clear()
                }
                val encoded =
                    Json.encodeToString(
                        MapSerializer(String.serializer(), String.serializer()),
                        snapshot.mapValues { it.value.toString() },
                    )
                try {
                    dataStore.edit { preferences -> preferences[cacheKey] = encoded }
                    persistedVersion = targetVersion
                    storedOrderIds.forEach { orderId ->
                        OperationTrace.subEvent(
                            log,
                            "storage-write",
                            "success",
                            "water detail cache stored orderId={}",
                            orderId,
                        )
                    }
                    OperationTrace.subEvent(
                        log,
                        "storage-write",
                        "success",
                        "water detail cache flushed entries={}",
                        snapshot.size,
                    )
                } catch (error: CancellationException) {
                    restorePendingOrderIds(storedOrderIds)
                    throw error
                } catch (error: IOException) {
                    restorePendingOrderIds(storedOrderIds)
                    OperationTrace.subEvent(
                        log,
                        "storage-write",
                        "failure",
                        "water detail cache store failed: {}",
                        error.message,
                    )
                }
            }
        }
    }

    /** 清空（登出时随会话一并清理），内存与磁盘均清除后返回。 */
    suspend fun clear() {
        flushMutex.withLock {
            synchronized(cache) {
                cache.clear()
                dirtyVersion = 0
                pendingOrderIds.clear()
            }
            persistedVersion = 0
            withContext(ioDispatcher) {
                try {
                    dataStore.edit { preferences -> preferences.remove(cacheKey) }
                    OperationTrace.subEvent(
                        log,
                        "storage-delete",
                        "success",
                        "water detail cache cleared",
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IOException) {
                    OperationTrace.subEvent(
                        log,
                        "storage-delete",
                        "failure",
                        "water detail cache clear failed: {}",
                        error.message,
                    )
                }
            }
        }
    }

    internal companion object {
        const val CAPACITY = 64
    }

    private fun restorePendingOrderIds(orderIds: List<String>) {
        if (orderIds.isEmpty()) {
            return
        }
        synchronized(cache) {
            pendingOrderIds.addAll(0, orderIds)
        }
    }
}
