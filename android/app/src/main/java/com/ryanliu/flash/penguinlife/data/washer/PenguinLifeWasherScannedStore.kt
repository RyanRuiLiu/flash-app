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
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherScannedStore")

/**
 * 扫码添加的洗衣机登记：支付成功后常驻主页卡（重启保留），订单终结即剔除。
 *
 * 随登记保存 `orderId` 与截取模式的池会话 `payToken`，供卡片刷新按订单判终结；
 * 整列密文落盘（payToken 为会话凭证），损坏按空表处理。
 */
@Serializable
data class PenguinLifeWasherScannedEntry(
    val goodsId: String,
    val name: String,
    val orderId: String,
    val payToken: String? = null,
    val createdAt: Long,
)

/** 扫码洗衣机登记表：DataStore SSOT，整列密文落盘。 */
@Singleton
class PenguinLifeWasherScannedStore
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val secretCipher: FlashSecretCipher,
    ) {
        /** 当前登记（首次添加顺序；同机重洗原位更新，格子位置不变）。 */
        val entries: Flow<List<PenguinLifeWasherScannedEntry>> =
            dataStore.data
                .map { stored -> decode(stored) }
                .catch { error ->
                    if (error is IllegalStateException || error is IOException) {
                        OperationTrace.event(
                            logger = log,
                            action = "storage-read",
                            category = "database",
                            outcome = "failure",
                            message = "scanned washer data flow terminated, using empty list",
                            error,
                        )
                        emit(emptyList())
                    } else {
                        throw error
                    }
                }

        /** 登记一台扫码洗衣机（同 goodsId 原位更新名称与订单引用）；落盘失败静默，取消异常向上传播。 */
        suspend fun register(entry: PenguinLifeWasherScannedEntry) {
            try {
                dataStore.edit { stored ->
                    val current = decode(stored)
                    val existingIndex =
                        current.indexOfFirst { item ->
                            item.goodsId == entry.goodsId
                        }
                    val next =
                        if (existingIndex >= 0) {
                            current.toMutableList().also { list -> list[existingIndex] = entry }
                        } else {
                            current + entry
                        }
                    stored[KEY] = encode(next)
                }
                OperationTrace.subEvent(
                    log,
                    "storage-write",
                    "success",
                    "scanned washer registered goodsId={}",
                    entry.goodsId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                OperationTrace.subEvent(
                    log,
                    "storage-write",
                    "failure",
                    "scanned washer register failed: {}",
                    error.message,
                )
            } catch (error: IllegalStateException) {
                OperationTrace.subEvent(
                    log,
                    "storage-write",
                    "failure",
                    "scanned washer register failed: {}",
                    error.message,
                )
            }
        }

        /** 移除登记（订单完成 / 失效 / 服务端判非）；落盘失败静默，下次刷新重剔。 */
        suspend fun remove(goodsId: String) {
            try {
                dataStore.edit { stored ->
                    stored[KEY] =
                        encode(decode(stored).filterNot { item -> item.goodsId == goodsId })
                }
                OperationTrace.subEvent(
                    log,
                    "storage-delete",
                    "success",
                    "scanned washer removed goodsId={}",
                    goodsId,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                OperationTrace.subEvent(
                    log,
                    "storage-delete",
                    "failure",
                    "scanned washer remove failed: {}",
                    error.message,
                )
            } catch (error: IllegalStateException) {
                OperationTrace.subEvent(
                    log,
                    "storage-delete",
                    "failure",
                    "scanned washer remove failed: {}",
                    error.message,
                )
            }
        }

        private fun decode(stored: Preferences): List<PenguinLifeWasherScannedEntry> =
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
                            "scanned washer cipher corrupt, using empty list: {}",
                            error.message,
                        )
                    }.getOrDefault(emptyList())
                }
                ?: emptyList()

        private fun encode(entries: List<PenguinLifeWasherScannedEntry>): String =
            secretCipher.encrypt(ENTRIES_JSON.encodeToString(LIST_SERIALIZER, entries))

        private companion object {
            val KEY = stringPreferencesKey("washer_scanned_devices")
            val LIST_SERIALIZER = ListSerializer(PenguinLifeWasherScannedEntry.serializer())
            val ENTRIES_JSON = Json
        }
    }
