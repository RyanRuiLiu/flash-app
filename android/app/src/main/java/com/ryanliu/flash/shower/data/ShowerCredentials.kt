package com.ryanliu.flash.shower.data

/**
 * 浴室本地账密。三字段均为空串时表示未配置。
 *
 * @property token 服务端身份标识，作为 `X-Identity` 发出；读类接口匿名可读，命令接口必须携带。
 * @property studentId 学号：同时为命令的业务参数（`cert_no`）与「我的」喷头的判据。
 * @property password 学生密码。
 */
data class ShowerCredentials(
    val token: String = "",
    val studentId: String = "",
    val password: String = "",
) {
    /** 是否已配置：身份标识 / 学号非空白，密码为 6 位数字。 */
    val isConfigured: Boolean
        get() =
            token.isNotBlank() &&
                studentId.isNotBlank() &&
                isValidPassword(password)

    companion object {
        const val PASSWORD_LENGTH = 6

        fun isValidPassword(value: String): Boolean = PASSWORD_DIGITS.matches(value)

        fun normalizePasswordInput(value: String): String =
            value.filter { char -> char.isDigit() }.take(PASSWORD_LENGTH)

        private val PASSWORD_DIGITS = Regex("^\\d{$PASSWORD_LENGTH}$")
    }
}
