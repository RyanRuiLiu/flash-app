package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.preferences.core.stringPreferencesKey

/** 浴室状态专属 Preferences 键。 */
internal object ShowerPreferenceKeys {
    /** 账密对列表整体（JSON 密文）：按添加顺序即优先级。 */
    val PAIRS = stringPreferencesKey("pairs")

    /** 账号会话（JSON 密文）：访问令牌、刷新令牌与账号展示信息。 */
    val AUTH_SESSION = stringPreferencesKey("auth_session")
}
