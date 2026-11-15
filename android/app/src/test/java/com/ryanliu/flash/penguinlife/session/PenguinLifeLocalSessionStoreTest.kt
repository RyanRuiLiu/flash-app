package com.ryanliu.flash.penguinlife.session

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private val TOKEN_KEY = stringPreferencesKey("token")
private val PHONE_KEY = stringPreferencesKey("phone")

/**
 * 会话本地存储回归测试：加解密落盘、明文迁移、损坏清理。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class PenguinLifeLocalSessionStoreTest {
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: PenguinLifeLocalSessionStore
    private val sessionHolder = PenguinLifeSessionHolder()
    private lateinit var cipher: FakePenguinLifeSecretCipher

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getFileStreamPath("test_session_store.preferences_pb")
        file.parentFile?.mkdirs()
        file.delete()
        dataStore =
            PreferenceDataStoreFactory.create(
                produceFile = { file },
            )
        cipher = FakePenguinLifeSecretCipher()
        store = PenguinLifeLocalSessionStore(dataStore, sessionHolder, cipher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun saveSession_roundTrip_restoresPlaintext() =
        testScope.runTest {
            store.saveSession(PenguinLifeSession(token = "tk-1", phone = "13800000000"))
            store.syncHolder(dataStore.data.first())
            assertEquals("tk-1", sessionHolder.session.token)
            assertEquals("13800000000", sessionHolder.session.phone)
        }

    @Test
    fun saveSession_diskCiphertextDiffersFromPlaintext() =
        testScope.runTest {
            store.saveSession(PenguinLifeSession(token = "tk-1", phone = ""))
            val raw = dataStore.data.first()[TOKEN_KEY] ?: ""
            assertNotEquals("tk-1", raw)
            assertTrue(cipher.isCiphertext(raw))
        }

    @Test
    fun syncHolder_plaintextToken_migratesInPlace() =
        testScope.runTest {
            dataStore.edit { preferences ->
                preferences[TOKEN_KEY] = "plain-token"
                preferences[PHONE_KEY] = ""
            }
            store.syncHolder(dataStore.data.first())
            assertEquals("plain-token", sessionHolder.session.token)
            val raw = dataStore.data.first()[TOKEN_KEY] ?: ""
            assertTrue(cipher.isCiphertext(raw))
        }

    @Test
    fun syncHolder_corruptCiphertext_clearsSession() =
        testScope.runTest {
            cipher.failDecrypt = true
            dataStore.edit { preferences ->
                preferences[TOKEN_KEY] = "ks1:broken-ciphertext"
                preferences[PHONE_KEY] = ""
            }
            store.syncHolder(dataStore.data.first())
            assertEquals(PenguinLifeSession(), sessionHolder.session)
        }
}
