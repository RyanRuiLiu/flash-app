package com.ryanliu.flash.penguinlife.data.washer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ryanliu.flash.core.logging.OperationTrace
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherLastSkuStore")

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

    /** 落盘失败静默（偏好仅辅助预选）；取消异常向上传播。 */
    override suspend fun store(skuName: String) {
        try {
            dataStore.edit { preferences -> preferences[key] = skuName }
            OperationTrace.subEvent(
                log,
                "storage-write",
                "success",
                "last washer sku stored",
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            OperationTrace.subEvent(
                log,
                "storage-write",
                "failure",
                "last washer sku store failed: {}",
                error.message,
            )
        } catch (error: IllegalStateException) {
            OperationTrace.subEvent(
                log,
                "storage-write",
                "failure",
                "last washer sku store failed: {}",
                error.message,
            )
        }
    }
}
