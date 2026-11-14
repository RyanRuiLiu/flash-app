package com.ryanliu.flash.shower.data.source.local

/** 浴室账密字段的加解密。磁盘仅存密文；进程内 Holder 仍为明文。 */
interface ShowerSecretCipher {
    fun encrypt(plaintext: String): String

    fun decrypt(ciphertext: String): String

    fun isCiphertext(value: String): Boolean
}
