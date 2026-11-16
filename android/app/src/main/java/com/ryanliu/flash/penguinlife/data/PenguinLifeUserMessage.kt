package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.toPenguinLifeError

/** 统一的网络类失败文案：传输失败（DNS/超时/无业务体 HTTP/解析）不再透出底层技术串。 */
internal const val NETWORK_FAILURE_MESSAGE = "网络异常，请稍后重试"

/** 业务族错误（服务端已给出原因）的服务端 msg 原文；传输/解析类返回 null。 */
fun Throwable.penguinLifeBusinessMessageOrNull(): String? =
    when (val error = toPenguinLifeError()) {
        is PenguinLifeError.NotLoggedIn -> error.message
        is PenguinLifeError.InvalidSmsCode -> error.message
        is PenguinLifeError.Business -> error.message
        is PenguinLifeError.NetworkError -> null
    }

/** 统一的用户可读文案：业务错误透传服务端 msg 原文；传输失败为统一网络文案。 */
fun Throwable.penguinLifeUserMessage(): String =
    penguinLifeBusinessMessageOrNull() ?: NETWORK_FAILURE_MESSAGE
