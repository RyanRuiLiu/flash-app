package com.ryanliu.flash.shower.data.source.remote

import kotlinx.serialization.json.Json

/** 浴室模块 JSON 解析配置：忽略未知字段与宽松字面量（弱 schema 兼容）。 */
internal val ShowerJson: Json =
    Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
