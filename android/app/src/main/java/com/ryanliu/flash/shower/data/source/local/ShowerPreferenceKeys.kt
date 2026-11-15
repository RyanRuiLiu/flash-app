package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** 浴室状态专属 Preferences 键。 */
internal object ShowerPreferenceKeys {
    val ENABLED = booleanPreferencesKey("enabled")

    /** API key（密文）：HTTP Bearer 身份。 */
    val APIKEY = stringPreferencesKey("apikey")

    /** 账密对列表整体（JSON 密文）：按添加顺序即优先级。 */
    val PAIRS = stringPreferencesKey("pairs")
}
