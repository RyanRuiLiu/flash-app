package com.ryanliu.flash.shower.data

import com.ryanliu.flash.shower.data.source.remote.ShowerApiConfig

/** 失败用户文案：业务失败（服务端原文经 IllegalStateException 携带）透传；传输失败统一网络文案。 */
internal fun showerFailureMessage(error: Throwable): String =
    when (error) {
        is IllegalStateException -> {
            error.message?.takeIf { text -> text.isNotBlank() }
                ?: ShowerApiConfig.NETWORK_FAILURE_MESSAGE
        }

        else -> {
            ShowerApiConfig.NETWORK_FAILURE_MESSAGE
        }
    }
