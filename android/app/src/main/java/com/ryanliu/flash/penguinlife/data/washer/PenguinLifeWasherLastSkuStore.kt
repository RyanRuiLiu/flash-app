package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 「上次选中的洗衣类型」偏好（按名称匹配，全局跨洗衣机）。 */
interface PenguinLifeWasherLastSkuStore {
    /** 上次选中的洗衣类型名称；从未选择或无记录时为 null。 */
    val lastSkuName: Flow<String?>

    /** 记录本次选中的洗衣类型名称。 */
    suspend fun store(skuName: String)
}

/** DataStore 实现。 */
class PenguinLifeWasherLastSkuStoreImpl(
    private val dataStore: DataStore<Preferences>,
) : PenguinLifeWasherLastSkuStore {
    private val key = stringPreferencesKey("washer_last_sku_name")

    override val lastSkuName: Flow<String?> =
        dataStore.data.map { preferences -> preferences[key]?.takeIf { it.isNotBlank() } }

    override suspend fun store(skuName: String) {
        dataStore.edit { preferences -> preferences[key] = skuName }
    }
}
