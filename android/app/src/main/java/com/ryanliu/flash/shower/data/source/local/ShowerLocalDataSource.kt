package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import timber.log.Timber

/**
 * 浴室状态本地数据源：凭据的 DataStore SSOT。
 *
 * apikey、延长服务密钥与账密对列表各自加密落盘；三键均未写入时按未配置
 * 发布（不写盘），密文损坏时清空凭据。Holder 仍持有明文。
 * 延长服务密钥为后增字段：旧版本存储缺失时按空串处理。
 */
class ShowerLocalDataSource(
    private val dataStore: DataStore<Preferences>,
    private val credentialsHolder: ShowerCredentialsHolder,
    private val secretCipher: FlashSecretCipher,
) {
    private val credentialsState = MutableStateFlow(credentialsHolder.credentials)

    /** 当前凭据；构造后经 syncHolder / saveCredentials 立即持有当前值。 */
    val credentials: StateFlow<ShowerCredentials> = credentialsState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeCredentials()) {
            is CredentialsDecode.Corrupt -> {
                Timber.w("浴室凭据密文损坏，清空本地凭据")
                clearCredentials()
            }

            is CredentialsDecode.Ok -> {
                publishCredentials(decoded.credentials)
            }
        }
        credentialsHolder.markHydrated()
    }

    suspend fun saveCredentials(credentials: ShowerCredentials) {
        dataStore.edit { prefs ->
            prefs[ShowerPreferenceKeys.APIKEY] = encryptField(credentials.apikey)
            prefs[ShowerPreferenceKeys.HOLD_API_KEY] = encryptField(credentials.holdApiKey)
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

    /** 解码凭据：两键均缺失为未配置（Empty，不写盘）；解密或解析失败为损坏。 */
    private fun Preferences.decodeCredentials(): CredentialsDecode =
        when {
            this[ShowerPreferenceKeys.APIKEY] == null &&
                this[ShowerPreferenceKeys.PAIRS] == null &&
                this[ShowerPreferenceKeys.HOLD_API_KEY] == null
            -> {
                CredentialsDecode.Ok(ShowerCredentials())
            }

            else -> {
                val apikey = decodeField(this[ShowerPreferenceKeys.APIKEY])
                // 旧版本存储无延长服务密钥键：缺失与解密失败均降级为空串（不影响常规凭据）。
                val holdApiKey = decodeField(this[ShowerPreferenceKeys.HOLD_API_KEY]).orEmpty()
                val pairsJson = decodeField(this[ShowerPreferenceKeys.PAIRS])
                val pairs =
                    pairsJson?.let {
                        runCatching {
                            PAIRS_JSON.decodeFromString(
                                PAIRS_SERIALIZER,
                                it,
                            )
                        }.getOrNull()
                    }
                if (apikey == null || pairs == null) {
                    CredentialsDecode.Corrupt
                } else {
                    CredentialsDecode.Ok(
                        ShowerCredentials(apikey = apikey, holdApiKey = holdApiKey, pairs = pairs),
                    )
                }
            }
        }

    private fun decodeField(raw: String?): String? =
        when {
            raw == null -> null
            raw.isEmpty() -> ""
            else -> runCatching { secretCipher.decrypt(raw) }.getOrNull()
        }

    private sealed class CredentialsDecode {
        data class Ok(
            val credentials: ShowerCredentials,
        ) : CredentialsDecode()

        data object Corrupt : CredentialsDecode()
    }

    private companion object {
        val PAIRS_SERIALIZER = ListSerializer(ShowerCredentialPair.serializer())
        val PAIRS_JSON = Json
    }
}
