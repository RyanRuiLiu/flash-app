package com.ryanliu.flash.shower.data

import com.ryanliu.flash.shower.data.source.remote.ShowerApiConfig

/** 失败用户文案：优先错误 message，空白回落「网络异常，请稍后重试」。 */
internal fun showerFailureMessage(error: Throwable): String =
    error.message?.takeIf { text -> text.isNotBlank() }
        ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE
