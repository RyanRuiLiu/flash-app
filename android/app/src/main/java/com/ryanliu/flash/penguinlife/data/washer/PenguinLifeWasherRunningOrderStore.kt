package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashSecretCipher
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherRunningOrderStore")

/** 建单成功的洗衣机运行订单：星火单带池会话 token，非星火单为 null（使用本人会话）。 */
@Serializable
data class PenguinLifeWasherRunningOrderEntry(
    val orderId: String,
    val goodsId: String,
    val payToken: String? = null,
    val createdAt: Long,
)

/**
 * 洗衣机运行订单登记表：DataStore SSOT，整列密文落盘。
 *
 * 星火与非星火建单成功均登记，主页卡按订单号直查详情取剩余时间，避免依赖 order/list
 * 的状态与商品匹配；密文损坏按空表处理（下次写盘自愈），订单终态或会话失效时由卡片刷新剔除。
 */
@Singleton
class PenguinLifeWasherRunningOrderStore
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val secretCipher: FlashSecretCipher,
    ) {
        /** 当前登记项（创建时间升序）。 */
        val entries: Flow<List<PenguinLifeWasherRunningOrderEntry>> =
            dataStore.data
                .map { stored -> decode(stored) }
                .catch { error ->
                    if (error is IllegalStateException || error is IOException) {
                        OperationTrace.event(
                            logger = log,
                            action = "storage-read",
                            category = "database",
                            outcome = "failure",
                            message = "running order data flow terminated, using empty list",
                            error,
                        )
                        emit(emptyList())
                    } else {
                        throw error
                    }
                }

        /** 登记一笔建单成功的运行订单；同订单号原位更新。落盘失败静默（内存链路不受影响），取消异常向上传播。 */
        suspend fun register(entry: PenguinLifeWasherRunningOrderEntry) {
            try {
                dataStore.edit { stored ->
                    val current = decode(stored).toMutableList()
                    val index = current.indexOfFirst { item -> item.orderId == entry.orderId }
                    if (index >= 0) {
                        current[index] = entry
                    } else {
                        current.add(entry)
                    }
                    stored[KEY] = encode(current)
                }
                OperationTrace.subEvent(
                    log,
                    "storage-write",
                    "success",
                    "running order registered orderId={}",
                    entry.orderId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                OperationTrace.subEvent(
                    log,
                    "storage-write",
                    "failure",
                    "running order register failed: {}",
                    error.message,
                )
            } catch (error: IllegalStateException) {
                OperationTrace.subEvent(
                    log,
                    "storage-write",
                    "failure",
                    "running order register failed: {}",
                    error.message,
                )
            }
        }

        /** 移除登记（已完成/已失效/会话失效）；落盘失败静默，下次刷新重剔。 */
        suspend fun remove(orderId: String) {
            try {
                dataStore.edit { stored ->
                    stored[KEY] =
                        encode(decode(stored).filterNot { item -> item.orderId == orderId })
                }
                OperationTrace.subEvent(
                    log,
                    "storage-delete",
                    "success",
                    "running order removed orderId={}",
                    orderId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                OperationTrace.subEvent(
                    log,
                    "storage-delete",
                    "failure",
                    "running order remove failed: {}",
                    error.message,
                )
            } catch (error: IllegalStateException) {
                OperationTrace.subEvent(
                    log,
                    "storage-delete",
                    "failure",
                    "running order remove failed: {}",
                    error.message,
                )
            }
        }

        private fun decode(stored: Preferences): List<PenguinLifeWasherRunningOrderEntry> =
            stored[KEY]
                ?.takeIf { it.isNotEmpty() }
                ?.let { raw ->
                    runCatching {
                        ENTRIES_JSON.decodeFromString(
                            LIST_SERIALIZER,
                            secretCipher.decrypt(raw),
                        )
                    }.onFailure { error ->
                        OperationTrace.subEvent(
                            log,
                            "storage-corrupt",
                            "failure",
                            "running order cipher corrupt, using empty list: {}",
                            error.message,
                        )
                    }.getOrDefault(emptyList())
                }
                ?: emptyList()

        private fun encode(entries: List<PenguinLifeWasherRunningOrderEntry>): String =
            secretCipher.encrypt(ENTRIES_JSON.encodeToString(LIST_SERIALIZER, entries))

        private companion object {
            /** 沿用原截取单登记的 key，兼容升级前的本地数据。 */
            val KEY = stringPreferencesKey("washer_interception_orders")
            val LIST_SERIALIZER = ListSerializer(PenguinLifeWasherRunningOrderEntry.serializer())
            val ENTRIES_JSON = Json
        }
    }
