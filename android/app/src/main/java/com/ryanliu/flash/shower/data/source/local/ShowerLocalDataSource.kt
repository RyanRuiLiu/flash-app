package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import com.ryanliu.flash.shower.data.ShowerPreferences
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 浴室状态本地数据源：偏好与账密的 DataStore SSOT。
 *
 * token/学号/密码经 [ShowerSecretCipher] 加密后落盘；Holder 仍持有明文。
 * 读取到明文时就地迁移为密文；密文损坏时清空账密。
 * [setEnabled] 关闭总开关时不会清除账密。
 */
class ShowerLocalDataSource(
    private val dataStore: DataStore<Preferences>,
    private val credentialsHolder: ShowerCredentialsHolder,
    private val secretCipher: ShowerSecretCipher,
) {
    private val credentialsState = MutableStateFlow(credentialsHolder.credentials)
    private val preferencesState = MutableStateFlow(ShowerPreferences())

    /** 当前偏好；DI 经 syncHolder 热加载后立刻持有磁盘值。 */
    val preferences: StateFlow<ShowerPreferences> = preferencesState.asStateFlow()

    /** 当前账密；构造后经 syncHolder / saveCredentials 立即持有当前值。 */
    val credentials: StateFlow<ShowerCredentials> = credentialsState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        preferencesState.value = stored.toShowerPreferences()
        when (val decoded = stored.decodeCredentials()) {
            is CredentialsDecode.Ok -> {
                if (decoded.needsMigration) {
                    saveCredentials(decoded.credentials)
                } else {
                    publishCredentials(decoded.credentials)
                }
            }

            CredentialsDecode.Corrupt -> {
                clearCredentials()
            }
        }
        credentialsHolder.markHydrated()
    }

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[ShowerPreferenceKeys.ENABLED] = enabled
        }
        preferencesState.value = preferencesState.value.copy(enabled = enabled)
    }

    suspend fun saveCredentials(credentials: ShowerCredentials) {
        dataStore.edit { prefs ->
            prefs[ShowerPreferenceKeys.TOKEN] = encryptField(credentials.token)
            prefs[ShowerPreferenceKeys.STUDENT_ID] = encryptField(credentials.studentId)
            prefs[ShowerPreferenceKeys.PASSWORD] = encryptField(credentials.password)
        }
        publishCredentials(credentials)
    }

    suspend fun clearCredentials() {
        saveCredentials(ShowerCredentials())
    }

    private fun publishCredentials(credentials: ShowerCredentials) {
        credentialsHolder.set(credentials)
        credentialsState.value = credentials
    }

    private fun encryptField(plaintext: String): String =
        if (plaintext.isEmpty()) {
            ""
        } else {
            secretCipher.encrypt(plaintext)
        }

    private fun Preferences.decodeCredentials(): CredentialsDecode {
        val tokenRaw = this[ShowerPreferenceKeys.TOKEN].orEmpty()
        val studentIdRaw = this[ShowerPreferenceKeys.STUDENT_ID].orEmpty()
        val passwordRaw = this[ShowerPreferenceKeys.PASSWORD].orEmpty()
        val token = decodeField(tokenRaw)
        val studentId = decodeField(studentIdRaw)
        val password = decodeField(passwordRaw)
        return if (token == null || studentId == null || password == null) {
            CredentialsDecode.Corrupt
        } else {
            val needsMigration =
                (tokenRaw.isNotEmpty() && !secretCipher.isCiphertext(tokenRaw)) ||
                    (studentIdRaw.isNotEmpty() && !secretCipher.isCiphertext(studentIdRaw)) ||
                    (passwordRaw.isNotEmpty() && !secretCipher.isCiphertext(passwordRaw))
            CredentialsDecode.Ok(
                credentials =
                    ShowerCredentials(
                        token = token,
                        studentId = studentId,
                        password = password,
                    ),
                needsMigration = needsMigration,
            )
        }
    }

    private fun decodeField(raw: String): String? =
        when {
            raw.isEmpty() -> ""
            !secretCipher.isCiphertext(raw) -> raw
            else -> runCatching { secretCipher.decrypt(raw) }.getOrNull()
        }
}

private fun Preferences.toShowerPreferences(): ShowerPreferences =
    ShowerPreferences(
        enabled = this[ShowerPreferenceKeys.ENABLED] ?: true,
    )

private sealed class CredentialsDecode {
    data class Ok(
        val credentials: ShowerCredentials,
        val needsMigration: Boolean,
    ) : CredentialsDecode()

    data object Corrupt : CredentialsDecode()
}
