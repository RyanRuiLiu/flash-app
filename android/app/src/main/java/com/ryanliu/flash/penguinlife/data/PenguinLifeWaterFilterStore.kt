package com.ryanliu.flash.penguinlife.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 喝水记录卡设备筛选偏好（跨启动记忆；null 为「全部」）。 */
class PenguinLifeWaterFilterStore(
    private val dataStore: DataStore<Preferences>,
) {
    private val key = stringPreferencesKey("water_stats_filter_goods_id")

    /** 当前筛选设备 goodsId；无记录为 null（全部）。 */
    val filterGoodsId: Flow<String?> =
        dataStore.data.map { preferences -> preferences[key]?.takeIf { it.isNotBlank() } }

    /** 记录筛选；null 清除记录回到「全部」。落盘失败静默（内存态仍有效）；取消异常向上传播。 */
    suspend fun setFilterGoodsId(goodsId: String?) {
        try {
            dataStore.edit { preferences ->
                if (goodsId == null) {
                    preferences.remove(key)
                } else {
                    preferences[key] = goodsId
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            // 落盘失败静默：内存态仍有效。
        }
    }
}
