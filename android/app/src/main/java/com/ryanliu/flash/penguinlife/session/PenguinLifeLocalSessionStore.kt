package com.ryanliu.flash.penguinlife.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.penguinlife.core.PenguinLifeSession
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeLocalSessionStore")

/** 会话本地存储的键。 */
private val TOKEN_KEY = stringPreferencesKey("token")
private val PHONE_KEY = stringPreferencesKey("phone")

private sealed class SessionDecode {
    data class Ok(
        val session: PenguinLifeSession,
    ) : SessionDecode()

    data object Corrupt : SessionDecode()
}

/**
 * 会话本地持久化：token/phone 经 [FlashSecretCipher] 加密落盘，
 * 读取时同步 [PenguinLifeSessionHolder]；密文损坏清空会话。
 */
class PenguinLifeLocalSessionStore(
    private val dataStore: DataStore<Preferences>,
    private val sessionHolder: PenguinLifeSessionHolder,
    private val secretCipher: FlashSecretCipher,
) {
    private val sessionStateFlow = MutableStateFlow(sessionHolder.session)
    private val hydratedStateFlow = MutableStateFlow(false)
    private var hydrationLogged = false

    /** 当前会话的响应式流：登录态变化实时发布。 */
    val session: StateFlow<PenguinLifeSession> = sessionStateFlow.asStateFlow()

    /** 磁盘首读是否完成；首页据此在登录态确定后发起首次统一刷新。 */
    val isHydrated: StateFlow<Boolean> = hydratedStateFlow.asStateFlow()

    /**
     * 用磁盘偏好同步内存会话；密文损坏时清空会话。
     */
    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeSession()) {
            is SessionDecode.Corrupt -> {
                OperationTrace.subEvent(
                    log,
                    "storage-corrupt",
                    "failure",
                    "session cipher corrupt, clearing local session",
                )
                clearSession()
            }

            is SessionDecode.Ok -> {
                publishSession(decoded.session)
            }
        }
        markHydrated()
        if (!hydrationLogged) {
            hydrationLogged = true
            OperationTrace.event(
                logger = log,
                action = "storage-read",
                category = "database",
                outcome = "success",
                message = "session hydrated loggedIn={}",
                sessionHolder.session.isLoggedIn,
            )
        }
    }

    /** 标记磁盘首读完成（含数据流异常终止路径），并放行 Holder 水合门控。 */
    fun markHydrated() {
        sessionHolder.markHydrated()
        hydratedStateFlow.value = true
    }

    suspend fun saveSession(session: PenguinLifeSession) {
        dataStore.edit { preferences ->
            preferences[TOKEN_KEY] = encryptField(session.token)
            preferences[PHONE_KEY] = encryptField(session.phone)
        }
        publishSession(session)
        if (session.token.isNotBlank()) {
            OperationTrace.subEvent(log, "storage-write", "success", "session stored")
        }
    }

    suspend fun clearSession() {
        saveSession(PenguinLifeSession())
        OperationTrace.subEvent(log, "storage-delete", "success", "session cleared")
    }

    private fun publishSession(session: PenguinLifeSession) {
        sessionHolder.set(session)
        sessionStateFlow.value = session
    }

    private fun encryptField(plaintext: String): String =
        if (plaintext.isEmpty()) "" else secretCipher.encrypt(plaintext)

    private fun decodeField(raw: String?): String? =
        when {
            raw.isNullOrEmpty() -> {
                ""
            }

            else -> {
                runCatching { secretCipher.decrypt(raw) }
                    .onFailure { error -> OperationTrace.failure(log, error, "胖乖本地会话解密失败") }
                    .getOrNull()
            }
        }

    private fun Preferences.decodeSession(): SessionDecode {
        val token = decodeField(this[TOKEN_KEY])
        val phone = decodeField(this[PHONE_KEY])
        if (token == null || phone == null) {
            return SessionDecode.Corrupt
        }
        return SessionDecode.Ok(PenguinLifeSession(token = token, phone = phone))
    }
}
