package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import com.ryanliu.flash.shower.data.ShowerPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 浴室状态本地数据源：偏好与凭据的 DataStore SSOT。
 *
 * apikey 与账密对列表各自加密落盘；密文损坏时清空凭据。Holder 仍持有明文。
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

    /** 当前凭据；构造后经 syncHolder / saveCredentials 立即持有当前值。 */
    val credentials: StateFlow<ShowerCredentials> = credentialsState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        preferencesState.value = stored.toShowerPreferences()
        when (val decoded = stored.decodeCredentials()) {
            null -> clearCredentials()
            else -> publishCredentials(decoded)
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
            prefs[ShowerPreferenceKeys.APIKEY] = encryptField(credentials.apikey)
            prefs[ShowerPreferenceKeys.PAIRS] =
                encryptField(PAIRS_JSON.encodeToString(PAIRS_SERIALIZER, credentials.pairs))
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

    /** 解码凭据；任一字段解密或解析失败返回 null（按损坏清空处理）。 */
    private fun Preferences.decodeCredentials(): ShowerCredentials? =
        decodeField(this[ShowerPreferenceKeys.APIKEY])?.let { apikey ->
            decodeField(this[ShowerPreferenceKeys.PAIRS])?.let { pairsJson ->
                runCatching { PAIRS_JSON.decodeFromString(PAIRS_SERIALIZER, pairsJson) }
                    .getOrNull()
                    ?.let { pairs -> ShowerCredentials(apikey = apikey, pairs = pairs) }
            }
        }

    private fun decodeField(raw: String?): String? =
        when {
            raw.isNullOrEmpty() -> null
            else -> runCatching { secretCipher.decrypt(raw) }.getOrNull()
        }

    private companion object {
        val PAIRS_SERIALIZER = ListSerializer(ShowerCredentialPair.serializer())
        val PAIRS_JSON = Json
    }
}

private fun Preferences.toShowerPreferences(): ShowerPreferences =
    ShowerPreferences(
        enabled = this[ShowerPreferenceKeys.ENABLED] ?: true,
    )
