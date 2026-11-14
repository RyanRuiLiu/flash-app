package com.ryanliu.flash.penguinlife.session

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 会话字段加解密契约。 */
interface PenguinLifeSecretCipher {
    fun encrypt(plaintext: String): String

    fun decrypt(ciphertext: String): String

    fun isCiphertext(value: String): Boolean
}

/**
 * Android Keystore AES-256-GCM 实现。
 *
 * 密文格式：`ks1:` + Base64(IV ∥ ciphertext+tag)；IV 由 Cipher 在加密时生成。
 */
internal class PenguinLifeKeystoreSecretCipher : PenguinLifeSecretCipher {
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator =
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec
                .Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val payload = ByteArray(iv.size + encrypted.size)
        iv.copyInto(payload)
        encrypted.copyInto(payload, iv.size)
        return CIPHERTEXT_PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    override fun decrypt(ciphertext: String): String {
        require(isCiphertext(ciphertext))
        val payload = Base64.decode(ciphertext.removePrefix(CIPHERTEXT_PREFIX), Base64.NO_WRAP)
        require(payload.size > IV_SIZE_BYTES)
        val iv = payload.copyOfRange(0, IV_SIZE_BYTES)
        val encrypted = payload.copyOfRange(IV_SIZE_BYTES, payload.size)
        val cipher =
            Cipher.getInstance(TRANSFORMATION).apply {
                init(
                    Cipher.DECRYPT_MODE,
                    getOrCreateKey(),
                    GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv),
                )
            }
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    override fun isCiphertext(value: String): Boolean = value.startsWith(CIPHERTEXT_PREFIX)

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "penguin_life_session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val CIPHERTEXT_PREFIX = "ks1:"
        const val KEY_SIZE_BITS = 256
        const val IV_SIZE_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}
