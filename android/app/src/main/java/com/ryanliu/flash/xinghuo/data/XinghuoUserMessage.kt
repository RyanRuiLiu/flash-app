package com.ryanliu.flash.xinghuo.data

/** 星火助手失败的用户文案：业务失败用服务端原文，传输失败统一网络文案。 */
internal fun Throwable.xinghuoUserMessage(): String =
    when (this) {
        is IllegalStateException -> message.orEmpty()
        else -> NETWORK_FAILURE_MESSAGE
    }

private const val NETWORK_FAILURE_MESSAGE = "网络异常，请稍后重试"
