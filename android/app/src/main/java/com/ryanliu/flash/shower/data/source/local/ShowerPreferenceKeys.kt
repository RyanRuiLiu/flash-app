package com.ryanliu.flash.shower.data.source.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** 浴室状态专属 Preferences 键。 */
internal object ShowerPreferenceKeys {
    val ENABLED = booleanPreferencesKey("enabled")
    val TOKEN = stringPreferencesKey("token")
    val STUDENT_ID = stringPreferencesKey("student_id")
    val PASSWORD = stringPreferencesKey("password")
}
