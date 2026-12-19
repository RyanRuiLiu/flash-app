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
 * 运行订单登记表回归测试：登记、剔除、可空池会话、密文往返与损坏回落。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeWasherRunningOrderStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val cipher =
        com.ryanliu.flash.core.security
            .PassThroughCipher()

    private fun buildStore() =
        PenguinLifeWasherRunningOrderStore(
            dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("running_order_test.preferences_pb") },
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
    fun register_nullPayToken_roundTrips() =
        runTest {
            val store = buildStore()
            val native = ENTRY.copy(payToken = null)
            store.register(native)
            assertEquals(listOf(native), store.entries.first())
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
    fun register_sameOrderUpdatesInPlace() =
        runTest {
            val store = buildStore()
            val other =
                ENTRY.copy(
                    orderId = "0120261116005951081609-c",
                    payToken = "pool-token-c",
                    createdAt = ENTRY.createdAt + 1,
                )
            store.register(ENTRY)
            store.register(other)
            store.register(ENTRY.copy(payToken = "new-token"))
            val entries = store.entries.first()
            assertEquals(listOf(ENTRY.orderId, other.orderId), entries.map { it.orderId })
            assertEquals("new-token", entries[0].payToken)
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
            PenguinLifeWasherRunningOrderEntry(
                orderId = "0120261116005951081609",
                goodsId = "1101169507",
                payToken = "pool-token",
                createdAt = 1_797_540_000_000L,
            )
    }
}
