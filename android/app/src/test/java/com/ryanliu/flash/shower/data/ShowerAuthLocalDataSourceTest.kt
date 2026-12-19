package com.ryanliu.flash.shower.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.core.security.PassThroughCipher
import com.ryanliu.flash.shower.data.source.local.ShowerAuthLocalDataSource
import com.ryanliu.flash.shower.data.source.local.ShowerPreferenceKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 账号会话本地数据源回归测试：持久化、水合与损坏清理。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
internal class ShowerAuthLocalDataSourceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun saveSession_persistsAndHydrates() =
        runBlocking {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("auth_local_test.preferences_pb") },
                )
            val holder = ShowerAuthSessionHolder()
            val source =
                ShowerAuthLocalDataSource(
                    dataStore = dataStore,
                    sessionHolder = holder,
                    secretCipher = PassThroughCipher(),
                )
            val session =
                ShowerAuthSession(
                    accessToken = "access-1",
                    refreshToken = "refresh-1",
                    subject = "subject-1",
                    username = "ryan",
                    name = "Ryan",
                )

            source.saveSession(session)

            assertEquals(session, holder.session)
            assertEquals(session, source.session.value)
            assertTrue(
                dataStore.data
                    .first()[ShowerPreferenceKeys.AUTH_SESSION]
                    .orEmpty()
                    .isNotBlank(),
            )
            val hydratedHolder = ShowerAuthSessionHolder()
            val hydratedSource =
                ShowerAuthLocalDataSource(
                    dataStore = dataStore,
                    sessionHolder = hydratedHolder,
                    secretCipher = PassThroughCipher(),
                )
            hydratedSource.syncHolder(dataStore.data.first())
            assertEquals(session, hydratedHolder.session)
            assertTrue(hydratedHolder.awaitHydration(0))
        }

    @Test
    fun corruptSession_clearsLocalSession() =
        runBlocking {
            val dataStore =
                PreferenceDataStoreFactory.create(
                    produceFile = { tempFolder.newFile("auth_corrupt_test.preferences_pb") },
                )
            val holder = ShowerAuthSessionHolder()
            val source =
                ShowerAuthLocalDataSource(
                    dataStore = dataStore,
                    sessionHolder = holder,
                    secretCipher = PassThroughCipher(),
                )
            dataStore.edit { prefs ->
                prefs[ShowerPreferenceKeys.AUTH_SESSION] = "not-a-session"
            }

            source.syncHolder(dataStore.data.first())

            assertFalse(holder.session.isLoggedIn)
            assertNull(dataStore.data.first()[ShowerPreferenceKeys.AUTH_SESSION])
        }
}
