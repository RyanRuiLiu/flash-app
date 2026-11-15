package com.ryanliu.flash.xinghuo.data.source.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** 星火助手专属 Preferences 键。 */
internal object XinghuoPreferenceKeys {
    /** 启用开关（明文布尔）：是否走星火助手。 */
    val ENABLED = booleanPreferencesKey("enabled")

    /** 登录账号（密文）。 */
    val ACCOUNT = stringPreferencesKey("account")

    /** 登录密码（密文）：用于会话失效后的自动重登。 */
    val PASSWORD = stringPreferencesKey("password")

    /** 会话 token（密文）：Bearer 凭据。 */
    val TOKEN = stringPreferencesKey("token")
}
