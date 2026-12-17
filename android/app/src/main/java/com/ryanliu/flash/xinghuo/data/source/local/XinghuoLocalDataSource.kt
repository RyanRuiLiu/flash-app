package com.ryanliu.flash.xinghuo.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.xinghuo.core.XinghuoSession
import com.ryanliu.flash.xinghuo.core.XinghuoSessionHolder
import com.ryanliu.flash.xinghuo.data.XinghuoSettingsState
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("XinghuoLocalDataSource")

/**
 * 星火助手本地数据源：开关与登录信息的 DataStore SSOT。
 *
 * 启用开关为明文布尔；账号、密码、token 各自加密落盘。三键均未写入时按未登录
 * 发布（不写盘）；密文损坏时清空登录信息。Holder 仍持有会话明文。
 */
class XinghuoLocalDataSource(
    private val dataStore: DataStore<Preferences>,
    private val sessionHolder: XinghuoSessionHolder,
    private val secretCipher: FlashSecretCipher,
) {
    private val settingsState = MutableStateFlow(XinghuoSettingsState())
    private var hydrationLogged = false

    /** 当前本地配置与会话；构造后经 syncHolder / saveLogin 立即持有当前值。 */
    val settings: StateFlow<XinghuoSettingsState> = settingsState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeAuth()) {
            is AuthDecode.Corrupt -> {
                OperationTrace.subEvent(
                    log,
                    "storage-corrupt",
                    "failure",
                    "xinghuo credentials corrupt, clearing local credentials",
                )
                clearAuth()
            }

            is AuthDecode.Ok -> {
                publish(decoded.enabled, decoded.session)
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
                message = "xinghuo login info hydrated loggedIn={}",
                sessionHolder.session.isLoggedIn,
            )
        }
    }

    suspend fun saveEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[XinghuoPreferenceKeys.ENABLED] = enabled
        }
        settingsState.update { current -> current.copy(enabled = enabled) }
        OperationTrace.subEvent(
            log,
            "storage-write",
            "success",
            "xinghuo enabled preference stored value={}",
            enabled,
        )
    }

    /** 保存登录信息：账号、密码、token 各自加密落盘，并发布进程内会话。 */
    suspend fun saveLogin(
        session: XinghuoSession,
        password: String,
    ) {
        dataStore.edit { prefs ->
            prefs[XinghuoPreferenceKeys.ACCOUNT] = encryptField(session.account)
            prefs[XinghuoPreferenceKeys.PASSWORD] = encryptField(password)
            prefs[XinghuoPreferenceKeys.TOKEN] = encryptField(session.token)
        }
        publish(settingsState.value.enabled, session)
        val action =
            if (session.token.isBlank() && session.account.isBlank()) {
                "storage-delete"
            } else {
                "storage-write"
            }
        OperationTrace.subEvent(log, action, "success", "xinghuo login info stored")
    }

    /** 清除本地登录信息（开关不动）。 */
    suspend fun clearAuth() {
        saveLogin(XinghuoSession(), password = "")
    }

    /** 已存登录凭据（解密后）；未配置/损坏/读取失败返回 null，供会话失效自动重登。 */
    suspend fun storedCredentials(): Pair<String, String>? =
        try {
            dataStore.data.first().let { stored ->
                val account = decodeField(stored[XinghuoPreferenceKeys.ACCOUNT])
                val password = decodeField(stored[XinghuoPreferenceKeys.PASSWORD])
                if (account.isNullOrBlank() || password.isNullOrBlank()) {
                    null
                } else {
                    account to password
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            OperationTrace.event(
                logger = log,
                action = "storage-read",
                category = "database",
                outcome = "failure",
                message = "xinghuo credentials read failed, continuing as unconfigured",
                error,
            )
            null
        }

    private fun publish(
        enabled: Boolean,
        session: XinghuoSession,
    ) {
        sessionHolder.set(session)
        settingsState.update { current -> current.copy(enabled = enabled, session = session) }
    }

    private fun encryptField(plaintext: String): String =
        if (plaintext.isEmpty()) {
            ""
        } else {
            secretCipher.encrypt(plaintext)
        }

    /** 解码登录信息：三键均缺失为未登录（Empty，不写盘）；解密失败为损坏。 */
    private fun Preferences.decodeAuth(): AuthDecode {
        val accountRaw = this[XinghuoPreferenceKeys.ACCOUNT]
        val passwordRaw = this[XinghuoPreferenceKeys.PASSWORD]
        val tokenRaw = this[XinghuoPreferenceKeys.TOKEN]
        val enabled = this[XinghuoPreferenceKeys.ENABLED] ?: false
        return when {
            accountRaw == null && passwordRaw == null && tokenRaw == null -> {
                AuthDecode.Ok(enabled = enabled, session = XinghuoSession())
            }

            else -> {
                decodeAuthFields(accountRaw, passwordRaw, tokenRaw, enabled)
            }
        }
    }

    private fun decodeAuthFields(
        accountRaw: String?,
        passwordRaw: String?,
        tokenRaw: String?,
        enabled: Boolean,
    ): AuthDecode {
        val account = decodeField(accountRaw)
        val password = decodeField(passwordRaw)
        val token = decodeField(tokenRaw)
        return if (account == null || password == null || token == null) {
            AuthDecode.Corrupt
        } else {
            AuthDecode.Ok(
                enabled = enabled,
                session = XinghuoSession(token = token, account = account),
            )
        }
    }

    private fun decodeField(raw: String?): String? =
        when {
            raw == null -> {
                null
            }

            raw.isEmpty() -> {
                ""
            }

            else -> {
                runCatching { secretCipher.decrypt(raw) }
                    .onFailure { error -> OperationTrace.failure(log, error, "星火本地凭据解密失败") }
                    .getOrNull()
            }
        }

    private sealed class AuthDecode {
        data class Ok(
            val enabled: Boolean,
            val session: XinghuoSession,
        ) : AuthDecode()

        data object Corrupt : AuthDecode()
    }
}
