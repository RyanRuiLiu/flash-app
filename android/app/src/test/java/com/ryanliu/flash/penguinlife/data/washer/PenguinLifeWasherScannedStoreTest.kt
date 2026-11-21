package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.ryanliu.flash.core.security.FlashSecretCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 扫码洗衣机登记表回归测试：登记、同机更新、剔除、并发落盘。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeWasherScannedStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val cipher = FakeScannedCipher()

    private fun buildStore() =
        PenguinLifeWasherScannedStore(
            dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("scanned_test.preferences_pb") },
                ),
            secretCipher = cipher,
        )

    @Test
    fun register_thenEntriesExposeItem() =
        runTest {
            val store = buildStore()
            store.register(ENTRY)
            assertEquals(listOf(ENTRY), store.entries.first())
        }

    @Test
    fun remove_dropsEntry() =
        runTest {
            val store = buildStore()
            store.register(ENTRY)
            store.remove(ENTRY.goodsId)
            assertTrue(store.entries.first().isEmpty())
        }

    @Test
    fun register_sameGoodsReplaces() =
        runTest {
            val store = buildStore()
            store.register(ENTRY)
            store.register(ENTRY.copy(orderId = "order-new", name = "洗烘一体"))
            val entries = store.entries.first()
            assertEquals(1, entries.size)
            assertEquals("order-new", entries.single().orderId)
            assertEquals("洗烘一体", entries.single().name)
        }

    @Test
    fun register_sameGoodsKeepsPosition() =
        runTest {
            val store = buildStore()
            val b = ENTRY.copy(goodsId = "1101178888", orderId = "order-b")
            store.register(ENTRY)
            store.register(b)
            // 同机重洗原位更新：登记顺序不变，卡片格子位置不跳动。
            store.register(ENTRY.copy(orderId = "order-new"))
            assertEquals(listOf("order-new", "order-b"), store.entries.first().map { it.orderId })
        }

    @Test
    fun register_multipleEntries_bothSurvive() =
        runTest {
            val store = buildStore()
            val a = ENTRY
            val b = ENTRY.copy(goodsId = "1101178888", orderId = "order-b")
            // 详情页登记与卡片剔除跨协程并发：编辑经 DataStore 串行原子应用，无丢失更新。
            withContext(Dispatchers.Default) {
                coroutineScope {
                    listOf(
                        async { store.register(a) },
                        async { store.register(b) },
                    ).awaitAll()
                }
            }
            val ids =
                store.entries
                    .first()
                    .map { it.goodsId }
                    .toSet()
            assertEquals(setOf(a.goodsId, b.goodsId), ids)
        }

    private companion object {
        val ENTRY =
            PenguinLifeWasherScannedEntry(
                goodsId = "1101177777",
                name = "洗衣机",
                orderId = "order-a",
                payToken = null,
                createdAt = 1_797_540_000_000L,
            )
    }
}

/** 测试假加解密器：直通不做变换。 */
private class FakeScannedCipher : FlashSecretCipher {
    override fun encrypt(plaintext: String): String = "enc:$plaintext"

    override fun decrypt(ciphertext: String): String = ciphertext.removePrefix("enc:")
}
