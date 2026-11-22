package com.ryanliu.flash.shower.data

import kotlinx.serialization.Serializable

/**
 * 浴室账密对：一个学号与它的密码。保存时两字段齐备才生效。
 */
@Serializable
data class ShowerCredentialPair(
    val studentId: String = "",
    val password: String = "",
)

/**
 * 浴室模块凭据：apikey（HTTP Bearer，常规接口）+ 延长服务密钥（hold 端点专用
 * API 密钥）+ 学号账密对列表（按添加顺序即优先级）。
 *
 * 分配前看喷头列表状态取第一个无占用的对；结算用占用学号对应的那对；
 * 「我们的」喷头 = 占用者学号在列表中。
 */
data class ShowerCredentials(
    val apikey: String = "",
    val holdApiKey: String = "",
    val pairs: List<ShowerCredentialPair> = emptyList(),
) {
    /** 是否已配置：apikey 非空白且至少一对齐备（保存时已过滤不完整对）。 */
    val isConfigured: Boolean
        get() = apikey.isNotBlank() && pairs.isNotEmpty()

    companion object {
        const val PASSWORD_LENGTH = 6

        fun isValidPassword(value: String): Boolean = PASSWORD_DIGITS.matches(value)

        /**
         * 设置页密码输入归一化：仅保留数字，最多 [PASSWORD_LENGTH] 位。
         *
         * @param value 原始输入。
         */
        fun normalizePasswordInput(value: String): String =
            value.filter { char -> char.isDigit() }.take(PASSWORD_LENGTH)

        private val PASSWORD_DIGITS = Regex("^\\d{$PASSWORD_LENGTH}$")
    }
}
