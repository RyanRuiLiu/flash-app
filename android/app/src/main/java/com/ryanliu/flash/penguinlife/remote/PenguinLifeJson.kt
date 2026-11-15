package com.ryanliu.flash.penguinlife.remote

import kotlinx.serialization.json.Json

/** 胖乖生活 JSON 解析配置：忽略未知字段（弱 schema 兼容）；显式 null 收敛为默认值。 */
internal val PenguinLifeJson: Json =
    Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
