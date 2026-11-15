package com.ryanliu.flash.penguinlife.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import timber.log.Timber

/** 会话本地存储的键。 */
private val TOKEN_KEY = stringPreferencesKey("token")
private val PHONE_KEY = stringPreferencesKey("phone")

private sealed class SessionDecode {
    data class Ok(
        val session: PenguinLifeSession,
        val needsMigration: Boolean,
    ) : SessionDecode()

    data object Corrupt : SessionDecode()
}

/**
 * 会话本地持久化：token/phone 经 [PenguinLifeSecretCipher] 加密落盘，
 * 读取时同步 [PenguinLifeSessionHolder]；读到明文就地迁移为密文；损坏密文清空会话。
 */
class PenguinLifeLocalSessionStore(
    private val dataStore: DataStore<Preferences>,
    private val sessionHolder: PenguinLifeSessionHolder,
    private val secretCipher: PenguinLifeSecretCipher,
) {
    private val sessionStateFlow = MutableStateFlow(sessionHolder.session)

    /** 当前会话的响应式流：登录态变化实时发布。 */
    val session: StateFlow<PenguinLifeSession> = sessionStateFlow.asStateFlow()

    /**
     * 用磁盘偏好同步内存会话；明文迁移与损坏清理都在此发生。
     */
    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeSession()) {
            is SessionDecode.Corrupt -> {
                Timber.w("会话密文损坏，清空本地会话")
                clearSession()
            }

            is SessionDecode.Ok -> {
                if (decoded.needsMigration) {
                    saveSession(decoded.session)
                } else {
                    publishSession(decoded.session)
                }
            }
        }
        sessionHolder.markHydrated()
    }

    suspend fun saveSession(session: PenguinLifeSession) {
        dataStore.edit { preferences ->
            preferences[TOKEN_KEY] = encryptField(session.token)
            preferences[PHONE_KEY] = encryptField(session.phone)
        }
        publishSession(session)
    }

    suspend fun clearSession() {
        saveSession(PenguinLifeSession())
    }

    private fun publishSession(session: PenguinLifeSession) {
        sessionHolder.set(session)
        sessionStateFlow.value = session
    }

    private fun encryptField(plaintext: String): String =
        if (plaintext.isEmpty()) "" else secretCipher.encrypt(plaintext)

    private fun decodeField(raw: String): String? =
        when {
            raw.isEmpty() -> ""
            !secretCipher.isCiphertext(raw) -> raw
            else -> runCatching { secretCipher.decrypt(raw) }.getOrNull()
        }

    private fun Preferences.decodeSession(): SessionDecode {
        val token = decodeField(this[TOKEN_KEY] ?: "")
        val phone = decodeField(this[PHONE_KEY] ?: "")
        if (token == null || phone == null) {
            return SessionDecode.Corrupt
        }
        val session = PenguinLifeSession(token = token, phone = phone)
        val needsMigration =
            listOf(this[TOKEN_KEY] ?: "", this[PHONE_KEY] ?: "").any { raw ->
                raw.isNotEmpty() && !secretCipher.isCiphertext(raw)
            }
        return SessionDecode.Ok(session, needsMigration)
    }
}
