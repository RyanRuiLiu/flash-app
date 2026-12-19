package com.ryanliu.flash.shower.data.source.remote

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * PKCE（RFC 7636）参数生成：S256 挑战值、URL 安全无填充编码。
 */
internal object ShowerPkce {
    private const val VERIFIER_BYTES = 32
    private const val STATE_BYTES = 24
    private val random = SecureRandom()

    /** 生成 43 字符的 code_verifier（32 字节 URL 安全 Base64 无填充）。 */
    fun newCodeVerifier(): String = base64Url(randomBytes(VERIFIER_BYTES))

    /** S256 挑战值：BASE64URL(SHA256(ASCII(code_verifier)))，无填充。 */
    fun challenge(verifier: String): String {
        val digest =
            MessageDigest
                .getInstance(
                    "SHA-256",
                ).digest(verifier.toByteArray(Charsets.US_ASCII))
        return base64Url(digest)
    }

    /** 生成授权请求 state，用于回调归属校验。 */
    fun newState(): String = base64Url(randomBytes(STATE_BYTES))

    private fun randomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    private fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
