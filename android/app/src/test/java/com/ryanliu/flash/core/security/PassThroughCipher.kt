package com.ryanliu.flash.core.security

/** 共享测试假加解密器：`enc:` 前缀直通，保证磁盘值不等于明文，不做加解密变换。 */
internal class PassThroughCipher : FlashSecretCipher {
    override fun encrypt(plaintext: String): String = "enc:$plaintext"

    override fun decrypt(ciphertext: String): String = ciphertext.removePrefix("enc:")
}
