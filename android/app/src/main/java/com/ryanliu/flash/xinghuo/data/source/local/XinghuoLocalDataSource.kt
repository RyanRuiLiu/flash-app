package com.ryanliu.flash.xinghuo.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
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
import timber.log.Timber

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

    /** 当前本地配置与会话；构造后经 syncHolder / saveLogin 立即持有当前值。 */
    val settings: StateFlow<XinghuoSettingsState> = settingsState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeAuth()) {
            is AuthDecode.Corrupt -> {
                Timber.w("星火助手本地登录信息密文损坏，清空本地登录信息")
                clearAuth()
            }

            is AuthDecode.Ok -> {
                publish(decoded.enabled, decoded.session)
            }
        }
        sessionHolder.markHydrated()
    }

    suspend fun saveEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[XinghuoPreferenceKeys.ENABLED] = enabled
        }
        settingsState.update { current -> current.copy(enabled = enabled) }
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
            Timber.w(error, "星火助手凭据读取失败，按未配置继续")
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
            raw == null -> null
            raw.isEmpty() -> ""
            else -> runCatching { secretCipher.decrypt(raw) }.getOrNull()
        }

    private sealed class AuthDecode {
        data class Ok(
            val enabled: Boolean,
            val session: XinghuoSession,
        ) : AuthDecode()

        data object Corrupt : AuthDecode()
    }
}
