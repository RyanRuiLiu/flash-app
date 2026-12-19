package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.shower.data.ShowerAuthSession
import com.ryanliu.flash.shower.data.ShowerAuthSessionHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerAuthLocalDataSource")

/**
 * 浴室账号会话本地数据源：会话的 DataStore SSOT。
 *
 * 会话整体序列化后加密落盘到单键；未写入时按空会话发布（不写盘），
 * 密文损坏或字段不完整时清空会话。Holder 仍持有明文会话。
 */
class ShowerAuthLocalDataSource(
    private val dataStore: DataStore<Preferences>,
    private val sessionHolder: ShowerAuthSessionHolder,
    private val secretCipher: FlashSecretCipher,
) {
    private val sessionState = MutableStateFlow(sessionHolder.session)
    private var hydrationLogged = false

    /** 当前会话；构造后经 syncHolder / saveSession 立即持有当前值。 */
    val session: StateFlow<ShowerAuthSession> = sessionState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeSession()) {
            is SessionDecode.Corrupt -> {
                OperationTrace.subEvent(
                    log,
                    "storage-corrupt",
                    "failure",
                    "shower auth session corrupt, clearing local session",
                )
                clearSession()
            }

            is SessionDecode.Ok -> {
                publishSession(decoded.session)
            }
        }
        sessionHolder.markHydrated()
        if (!hydrationLogged) {
            hydrationLogged = true
            OperationTrace.event(
                logger = log,
                action = "storage-read",
                category = "database",
                outcome = "success",
                message = "shower auth session hydrated loggedIn={} user={}",
                sessionHolder.session.isLoggedIn,
                sessionHolder.session.username,
            )
        }
    }

    suspend fun saveSession(session: ShowerAuthSession) {
        val published = if (session.isLoggedIn) session else ShowerAuthSession()
        dataStore.edit { prefs ->
            if (published.isLoggedIn) {
                prefs[ShowerPreferenceKeys.AUTH_SESSION] =
                    secretCipher.encrypt(
                        SESSION_JSON.encodeToString(ShowerAuthSession.serializer(), published),
                    )
            } else {
                prefs.remove(ShowerPreferenceKeys.AUTH_SESSION)
            }
        }
        publishSession(published)
        val action = if (published.isLoggedIn) "storage-write" else "storage-delete"
        OperationTrace.subEvent(
            log,
            action,
            "success",
            "shower auth session stored loggedIn={} user={}",
            published.isLoggedIn,
            published.username,
        )
    }

    suspend fun clearSession() {
        saveSession(ShowerAuthSession())
    }

    private fun publishSession(session: ShowerAuthSession) {
        sessionHolder.set(session)
        sessionState.value = session
    }

    /** 解码会话：键缺失为空会话；解密或解析失败、字段不完整为损坏。 */
    private fun Preferences.decodeSession(): SessionDecode {
        val raw =
            this[ShowerPreferenceKeys.AUTH_SESSION] ?: return SessionDecode.Ok(ShowerAuthSession())
        return decodeStoredSession(raw)
    }

    private fun decodeStoredSession(raw: String): SessionDecode {
        val plaintext =
            runCatching { secretCipher.decrypt(raw) }
                .onFailure { error -> OperationTrace.failure(log, error, "浴室本地会话解密失败") }
                .getOrNull() ?: return SessionDecode.Corrupt
        val session =
            runCatching {
                SESSION_JSON.decodeFromString(ShowerAuthSession.serializer(), plaintext)
            }.onFailure { error -> OperationTrace.failure(log, error, "浴室本地会话解析失败") }
                .getOrNull()
        return if (session != null && session.isLoggedIn) {
            SessionDecode.Ok(session)
        } else {
            SessionDecode.Corrupt
        }
    }

    private sealed class SessionDecode {
        data class Ok(
            val session: ShowerAuthSession,
        ) : SessionDecode()

        data object Corrupt : SessionDecode()
    }

    private companion object {
        val SESSION_JSON = Json
    }
}
