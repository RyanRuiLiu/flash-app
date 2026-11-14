package com.ryanliu.flash.penguinlife.remote

import java.security.MessageDigest

/**
 * 胖乖生活官方 App SHA-256 签名（小写 hex）。默认密钥取 [PenguinLifeApiConfig.APP_SECRET]。
 *
 * 登录组请求（空 token）仍计算 sign。
 *
 * @param appSecret 加签密钥；测试传入独立测试值。
 */
internal class PenguinLifeSignCalculator(
    private val appSecret: String = PenguinLifeApiConfig.APP_SECRET,
) {
    /**
     * 计算请求签名。
     *
     * 明文：`appSecret=&channel=android_app&timestamp=&token=&version=&/<path>`
     *
     * @param encodedPath URL 编码路径，须以 `/` 开头（与 `HttpUrl.encodedPath` 一致）。
     * @param token 会话 token；未登录传空串。
     * @param timestamp 与 Header `timestamp` 相同的毫秒时间戳字符串。
     */
    fun sign(
        encodedPath: String,
        token: String,
        timestamp: String,
    ): String {
        val path = normalizeEncodedPath(encodedPath)
        val raw =
            "appSecret=$appSecret" +
                "&channel=${PenguinLifeApiConfig.CHANNEL}" +
                "&timestamp=$timestamp" +
                "&token=$token" +
                "&version=${PenguinLifeApiConfig.VERSION}" +
                "&$path"
        return sha256HexLowercase(raw)
    }

    /**
     * 开阀/下单风控专用 `orderRiskSign`（与 Header lat/lng/imei 同一组字符串）。
     *
     * 明文：
     * `appSecret=&categoryCode=&channel=&imei=&lat=&lng=&timestamp=&token=&version=&/<path>`
     */
    fun orderRiskSign(
        token: String,
        timestamp: String,
        imei: String,
        lat: String,
        lng: String,
        categoryCode: String = PenguinLifeApiConfig.CATEGORY_CODE_WATER_DISPENSER,
        encodedPath: String = "/${PenguinLifeApiConfig.PATH_GOODS_WATER_UNLOCK}",
    ): String {
        val path = normalizeEncodedPath(encodedPath)
        val raw =
            "appSecret=$appSecret" +
                "&categoryCode=$categoryCode" +
                "&channel=${PenguinLifeApiConfig.CHANNEL}" +
                "&imei=$imei" +
                "&lat=$lat" +
                "&lng=$lng" +
                "&timestamp=$timestamp" +
                "&token=$token" +
                "&version=${PenguinLifeApiConfig.VERSION}" +
                "&$path"
        return sha256HexLowercase(raw)
    }
}

private fun normalizeEncodedPath(encodedPath: String): String =
    if (encodedPath.startsWith("/")) {
        encodedPath
    } else {
        "/$encodedPath"
    }

private const val SHA_256 = "SHA-256"
private const val HEX_MASK = 0xFF
private const val HEX_NIBBLE_SHIFT = 4
private const val HEX_NIBBLE_MASK = 0x0F
private const val HEX_DIGITS = "0123456789abcdef"

private fun sha256HexLowercase(value: String): String {
    val digest =
        MessageDigest
            .getInstance(SHA_256)
            .digest(value.toByteArray(Charsets.UTF_8))
    val chars = CharArray(digest.size * 2)
    digest.forEachIndexed { index, byte ->
        val unsigned = byte.toInt() and HEX_MASK
        chars[index * 2] = HEX_DIGITS[unsigned ushr HEX_NIBBLE_SHIFT]
        chars[index * 2 + 1] = HEX_DIGITS[unsigned and HEX_NIBBLE_MASK]
    }
    return String(chars)
}
