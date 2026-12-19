package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.security.FlashSecretCipher
import com.ryanliu.flash.shower.data.ShowerCredentialPair
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerLocalDataSource")

/**
 * 浴室状态本地数据源：账密对列表的 DataStore SSOT。
 *
 * 账密对列表整体加密落盘；键未写入时按空列表发布（不写盘），
 * 密文损坏时清空账密对。Holder 仍持有明文。
 */
class ShowerLocalDataSource(
    private val dataStore: DataStore<Preferences>,
    private val credentialsHolder: ShowerCredentialsHolder,
    private val secretCipher: FlashSecretCipher,
) {
    private val credentialsState = MutableStateFlow(credentialsHolder.credentials)
    private var hydrationLogged = false

    /** 当前账密对；构造后经 syncHolder / saveCredentials 立即持有当前值。 */
    val credentials: StateFlow<ShowerCredentials> = credentialsState.asStateFlow()

    suspend fun syncHolder(stored: Preferences) {
        when (val decoded = stored.decodeCredentials()) {
            is CredentialsDecode.Corrupt -> {
                OperationTrace.subEvent(
                    log,
                    "storage-corrupt",
                    "failure",
                    "shower credential pairs corrupt, clearing local credential pairs",
                )
                clearCredentials()
            }

            is CredentialsDecode.Ok -> {
                publishCredentials(decoded.credentials)
            }
        }
        credentialsHolder.markHydrated()
        if (!hydrationLogged) {
            hydrationLogged = true
            OperationTrace.event(
                logger = log,
                action = "storage-read",
                category = "database",
                outcome = "success",
                message = "shower credential pairs hydrated pairs={}",
                credentialsHolder.credentials.pairs.size,
            )
        }
    }

    suspend fun saveCredentials(credentials: ShowerCredentials) {
        dataStore.edit { prefs ->
            if (credentials.pairs.isEmpty()) {
                prefs.remove(ShowerPreferenceKeys.PAIRS)
            } else {
                prefs[ShowerPreferenceKeys.PAIRS] =
                    encryptField(PAIRS_JSON.encodeToString(PAIRS_SERIALIZER, credentials.pairs))
            }
        }
        publishCredentials(credentials)
        val action = if (credentials.pairs.isEmpty()) "storage-delete" else "storage-write"
        OperationTrace.subEvent(
            log,
            action,
            "success",
            "shower credential pairs stored pairs={}",
            credentials.pairs.size,
        )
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

    /** 解码账密对：键缺失为空列表（不写盘）；解密或解析失败为损坏。 */
    private fun Preferences.decodeCredentials(): CredentialsDecode {
        val raw =
            this[ShowerPreferenceKeys.PAIRS] ?: return CredentialsDecode.Ok(ShowerCredentials())
        return decodeStoredPairs(raw)
    }

    private fun decodeStoredPairs(raw: String): CredentialsDecode {
        val pairsJson =
            decodeField(raw) ?: return CredentialsDecode.Corrupt
        val pairs =
            runCatching {
                PAIRS_JSON.decodeFromString(PAIRS_SERIALIZER, pairsJson)
            }.onFailure { error -> OperationTrace.failure(log, error, "浴室账号列表解析失败") }
                .getOrNull()
        return if (pairs == null) {
            CredentialsDecode.Corrupt
        } else {
            CredentialsDecode.Ok(ShowerCredentials(pairs = pairs))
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
                    .onFailure { error -> OperationTrace.failure(log, error, "浴室本地凭据解密失败") }
                    .getOrNull()
            }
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
