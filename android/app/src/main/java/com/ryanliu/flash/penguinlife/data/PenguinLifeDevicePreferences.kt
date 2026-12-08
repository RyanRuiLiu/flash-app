package com.ryanliu.flash.penguinlife.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.ryanliu.flash.core.logging.OperationTrace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeDevicePreferences")

/** 设备控制偏好（积分抵扣开关），持久化于胖乖生活 DataStore。 */
class PenguinLifeDevicePreferences(
    private val dataStore: DataStore<Preferences>,
) {
    private val key = booleanPreferencesKey("device_use_points_discount")

    /** 开阀 promotions 是否使用积分抵扣；缺省关闭。 */
    val usePointsDiscount: Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[key] ?: false }

    suspend fun setUsePointsDiscount(value: Boolean) {
        dataStore.edit { preferences -> preferences[key] = value }
        OperationTrace.subEvent(
            log,
            "storage-write",
            "success",
            "points discount preference stored value={}",
            value,
        )
    }
}
