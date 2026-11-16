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
 * 截取订单登记表回归测试：登记、剔除、密文往返与损坏回落。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeWasherInterceptionStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val cipher = FakeCipher()

    private fun buildStore() =
        PenguinLifeWasherInterceptionStore(
            dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("interception_test.preferences_pb") },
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
            store.remove(ENTRY.orderId)
            assertTrue(store.entries.first().isEmpty())
        }

    @Test
    fun register_sameOrderReplaces() =
        runTest {
            val store = buildStore()
            store.register(ENTRY)
            store.register(ENTRY.copy(payToken = "new-token"))
            val entries = store.entries.first()
            assertEquals(1, entries.size)
            assertEquals("new-token", entries.single().payToken)
        }

    @Test
    fun register_concurrentEntries_bothSurvive() =
        runTest {
            val store = buildStore()
            val a = ENTRY
            val b = ENTRY.copy(orderId = "0120261116005951081609-b", payToken = "pool-token-b")
            // 卡片刷新剔除与协调器登记跨协程并发：编辑经 DataStore 串行原子应用，无丢失更新。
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
                    .map { it.orderId }
                    .toSet()
            assertEquals(setOf(a.orderId, b.orderId), ids)
        }

    private companion object {
        val ENTRY =
            PenguinLifeWasherInterceptionEntry(
                orderId = "0120261116005951081609",
                goodsId = "1101169507",
                payToken = "pool-token",
                createdAt = 1_797_540_000_000L,
            )
    }
}

/** 测试假加解密器：直通不做变换。 */
private class FakeCipher : FlashSecretCipher {
    override fun encrypt(plaintext: String): String = "enc:$plaintext"

    override fun decrypt(ciphertext: String): String = ciphertext.removePrefix("enc:")
}
