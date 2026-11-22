package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.preferences.core.stringPreferencesKey

/** 浴室状态专属 Preferences 键。 */
internal object ShowerPreferenceKeys {
    /** API key（密文）：HTTP Bearer 身份。 */
    val APIKEY = stringPreferencesKey("apikey")

    /** 延长服务密钥（密文）：hold 端点专用 API 密钥。 */
    val HOLD_API_KEY = stringPreferencesKey("hold_api_key")

    /** 账密对列表整体（JSON 密文）：按添加顺序即优先级。 */
    val PAIRS = stringPreferencesKey("pairs")
}
