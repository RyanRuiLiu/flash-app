package com.ryanliu.flash.penguinlife.session

import com.ryanliu.flash.core.security.FlashSecretCipher

/**
 * 可逆、不依赖 Keystore 的 [FlashSecretCipher] 测试替身。
 *
 * 密文为 `ks1:` 前缀加反转明文，保证磁盘值不等于明文。
 */
internal class FakeFlashSecretCipher(
    var failDecrypt: Boolean = false,
) : FlashSecretCipher {
    override fun encrypt(plaintext: String): String = PREFIX + plaintext.reversed()

    override fun decrypt(ciphertext: String): String {
        require(ciphertext.startsWith(PREFIX))
        if (failDecrypt) {
            error("bad ciphertext")
        }
        return ciphertext.removePrefix(PREFIX).reversed()
    }

    companion object {
        const val PREFIX = "ks1:"
    }
}
