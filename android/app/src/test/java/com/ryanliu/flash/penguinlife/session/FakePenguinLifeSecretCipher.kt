package com.ryanliu.flash.penguinlife.session

/**
 * 可逆、不依赖 Keystore 的 [PenguinLifeSecretCipher] 测试替身。
 *
 * 密文为 `ks1:` 前缀加反转明文，保证磁盘值不等于明文。
 */
internal class FakePenguinLifeSecretCipher(
    var failDecrypt: Boolean = false,
) : PenguinLifeSecretCipher {
    override fun encrypt(plaintext: String): String = PREFIX + plaintext.reversed()

    override fun decrypt(ciphertext: String): String {
        require(isCiphertext(ciphertext))
        if (failDecrypt) {
            error("bad ciphertext")
        }
        return ciphertext.removePrefix(PREFIX).reversed()
    }

    override fun isCiphertext(value: String): Boolean = value.startsWith(PREFIX)

    companion object {
        const val PREFIX = "ks1:"
    }
}
