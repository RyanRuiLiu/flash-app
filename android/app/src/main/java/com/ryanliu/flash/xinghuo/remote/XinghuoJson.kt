package com.ryanliu.flash.xinghuo.remote

import kotlinx.serialization.json.Json

/** 星火助手响应解析：忽略未知字段（服务端新增字段不得打断解析），宽松字面量。 */
internal val XinghuoJson: Json =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
