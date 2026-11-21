package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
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
import timber.log.Timber

/** 支付成功的截取模式订单：凭对应池会话 token 在主页卡查询剩余时间。 */
@Serializable
data class PenguinLifeWasherInterceptionEntry(
    val orderId: String,
    val goodsId: String,
    val payToken: String,
    val createdAt: Long,
)

/**
 * 截取模式订单登记表：DataStore SSOT，整列密文落盘。
 * 密文损坏按空表处理（下次写盘自愈）；orderStatus 非「使用中」或 token 失效时由卡片刷新剔除。
 */
@Singleton
class PenguinLifeWasherInterceptionStore
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val secretCipher: FlashSecretCipher,
    ) {
        /** 当前登记项（创建时间升序）。 */
        val entries: Flow<List<PenguinLifeWasherInterceptionEntry>> =
            dataStore.data
                .map { stored -> decode(stored) }
                .catch { error ->
                    if (error is IllegalStateException || error is IOException) {
                        Timber.e(error, "截取订单登记数据流终止，按空表继续")
                        emit(emptyList())
                    } else {
                        throw error
                    }
                }

        /** 登记一笔支付成功的截取订单；落盘失败静默（内存链路不受影响），取消异常向上传播。 */
        suspend fun register(entry: PenguinLifeWasherInterceptionEntry) {
            try {
                dataStore.edit { stored ->
                    val current = decode(stored).filterNot { item -> item.orderId == entry.orderId }
                    stored[KEY] = encode(current + entry)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                Timber.w(error, "截取订单登记落盘失败，跳过")
            } catch (error: IllegalStateException) {
                Timber.w(error, "截取订单登记落盘失败，跳过")
            }
        }

        /** 移除登记（已完成/已失效/token 失效）；落盘失败静默，下次刷新重剔。 */
        suspend fun remove(orderId: String) {
            try {
                dataStore.edit { stored ->
                    stored[KEY] =
                        encode(decode(stored).filterNot { item -> item.orderId == orderId })
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                Timber.w(error, "截取订单登记移除落盘失败，下次刷新重剔")
            } catch (error: IllegalStateException) {
                Timber.w(error, "截取订单登记移除落盘失败，下次刷新重剔")
            }
        }

        private fun decode(stored: Preferences): List<PenguinLifeWasherInterceptionEntry> =
            stored[KEY]
                ?.takeIf { it.isNotEmpty() }
                ?.let { raw ->
                    runCatching {
                        ENTRIES_JSON.decodeFromString(
                            LIST_SERIALIZER,
                            secretCipher.decrypt(raw),
                        )
                    }.onFailure { error ->
                        Timber.w(error, "截取订单登记密文损坏，按空表处理")
                    }.getOrDefault(emptyList())
                }
                ?: emptyList()

        private fun encode(entries: List<PenguinLifeWasherInterceptionEntry>): String =
            secretCipher.encrypt(ENTRIES_JSON.encodeToString(LIST_SERIALIZER, entries))

        private companion object {
            val KEY = stringPreferencesKey("washer_interception_orders")
            val LIST_SERIALIZER = ListSerializer(PenguinLifeWasherInterceptionEntry.serializer())
            val ENTRIES_JSON = Json
        }
    }
