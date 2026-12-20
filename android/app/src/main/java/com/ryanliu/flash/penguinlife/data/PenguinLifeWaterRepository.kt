package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiEnvelope
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import java.math.BigDecimal
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 饮水订单分页拉取常量。 */
internal object PenguinLifeWaterPaging {
    const val PAGE_SIZE = 30
    const val MAX_PAGES = 10
    const val DETAIL_RETRY = 1
}

/** 分页不完整异常：整次刷新失败，不写部分统计。 */
internal class PenguinLifeWaterPaginationIncomplete : Exception("饮水订单过多，无法完成摘要统计")

/** 最近一次成功刷新的订单明细与统计窗口；筛选切换时本地重算，不重新请求。 */
data class PenguinLifeWaterOrdersSnapshot(
    val orders: List<PenguinLifeWaterIncludedOrder>,
    val boundaries: PenguinLifeWaterDayBoundaries,
)

/**
 * 饮水订单仓库：order/list 分页 → order/detail（LRU 缓存）→ 订单明细快照。
 *
 * 分页未完成或任一详情最终失败时整次失败，不写部分统计；
 * 展示层失败时清快照，卡片以「—」呈现。
 */
@Suppress("TooManyFunctions")
class PenguinLifeWaterRepository(
    private val remote: PenguinLifeRemoteDataSource,
    private val detailCache: PenguinLifeWaterDetailCache,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val ordersSnapshotState = MutableStateFlow<PenguinLifeWaterOrdersSnapshot?>(null)

    /** 订单明细快照（筛选与聚合的数据源）。 */
    val ordersSnapshot: StateFlow<PenguinLifeWaterOrdersSnapshot?> =
        ordersSnapshotState.asStateFlow()

    /** 清空详情缓存与订单快照（登出时随会话一并清理）。 */
    suspend fun clearCaches() {
        detailCache.clear()
        ordersSnapshotState.value = null
    }

    /** 重置订单快照（刷新失败时清旧数据，卡片以「—」呈现）。 */
    fun resetOrdersSnapshot() {
        ordersSnapshotState.value = null
    }

    /**
     * 刷新近 7 天饮水订单明细。
     */
    suspend fun refreshWaterOrders(
        isCurrent: () -> Boolean = { true },
    ): Result<PenguinLifeWaterOrdersSnapshot> =
        withContext(ioDispatcher) {
            runCatching {
                coroutineScope {
                    // 缓存恢复与订单列表网络请求并行；详情查询前再等待缓存就绪，避免首屏请求被磁盘读取串行阻塞。
                    val cacheLoad = async { detailCache.ensureLoaded() }
                    val boundaries = PenguinLifeWaterDayBoundaries(ZoneId.systemDefault())
                    val listItems = paginateWaterOrders(boundaries)
                    val candidates = filterCandidates(listItems, boundaries)
                    cacheLoad.await()
                    val included = fetchIncludedOrders(candidates)
                    val snapshot =
                        PenguinLifeWaterOrdersSnapshot(orders = included, boundaries = boundaries)
                    if (!isCurrent()) {
                        throw CancellationException("session changed")
                    }
                    ordersSnapshotState.value = snapshot
                    // 快照已发布给界面，随后合并落盘本轮新增详情；失败不影响展示。
                    detailCache.flush()
                    snapshot
                }
            }.onFailure { error ->
                // CancellationException 必须向上传播：吞成 Result.failure 会把取消伪装成网络错误。
                if (error is CancellationException) {
                    throw error
                }
            }
        }

    /** 分页拉取饮水订单，直到覆盖近 7 天窗口或短页；超过上限整次失败。 */
    private suspend fun paginateWaterOrders(
        boundaries: PenguinLifeWaterDayBoundaries,
    ): List<JsonObject> {
        val items = mutableListOf<JsonObject>()
        val seenIds = mutableSetOf<String>()
        var page = 1
        while (page <= PenguinLifeWaterPaging.MAX_PAGES) {
            val envelope =
                fetchOrderListPage(page).getOrThrow()
            envelope.requireSuccess()
            val pageItems = extractPageItems(envelope)
            val fresh =
                pageItems.filter { item ->
                    val id = itemNavigationId(item)
                    id != null && seenIds.add(id)
                }
            items += fresh
            if (pageItems.size < PenguinLifeWaterPaging.PAGE_SIZE) {
                return items
            }
            val earliest =
                fresh
                    .mapNotNull {
                        parseWaterCreateTime(
                            itemFieldValue(it, KEY_CREATE_TIME),
                        )
                    }.minOrNull()
            if (earliest != null && earliest.isBefore(boundaries.last7DaysStart)) {
                return items
            }
            page += 1
        }
        throw PenguinLifeWaterPaginationIncomplete()
    }

    private suspend fun fetchOrderListPage(page: Int): Result<PenguinLifeApiEnvelope> =
        remote.orderList(
            fields =
                mapOf(
                    PenguinLifeApiConfig.FIELD_PAGE to page.toString(),
                    PenguinLifeApiConfig.FIELD_PAGE_SIZE to
                        PenguinLifeWaterPaging.PAGE_SIZE.toString(),
                    PenguinLifeApiConfig.FIELD_ORDER_STATUS to
                        PenguinLifeApiConfig.ORDER_STATUS_ALL,
                    PenguinLifeApiConfig.FIELD_DISPLAY_TAG to
                        PenguinLifeApiConfig.DISPLAY_TAG_WATER,
                ),
        )

    /** 过滤出 createTime 落在近 7 天窗口的列表项。 */
    private fun filterCandidates(
        items: List<JsonObject>,
        boundaries: PenguinLifeWaterDayBoundaries,
    ): List<JsonObject> =
        items.filter { item ->
            val time =
                parseWaterCreateTime(itemFieldValue(item, KEY_CREATE_TIME))
                    ?: return@filter false
            time >= boundaries.last7DaysStart && time < boundaries.tomorrowStart
        }

    /** 拉取详情并解析订单；无效订单（无 id/时间/饮水量）剔除，详情最终失败则整次失败。 */
    private suspend fun fetchIncludedOrders(
        candidates: List<JsonObject>,
    ): List<PenguinLifeWaterIncludedOrder> =
        coroutineScope {
            candidates
                .map { item -> async { fetchIncludedOrder(item) } }
                .awaitAll()
                .filterNotNull()
        }

    private suspend fun fetchIncludedOrder(item: JsonObject): PenguinLifeWaterIncludedOrder? {
        val orderId = itemNavigationId(item)
        val createTime = parseWaterCreateTime(itemFieldValue(item, KEY_CREATE_TIME))
        val detail =
            if (orderId != null && createTime != null) fetchDetailWithRetry(orderId) else null
        val volumeMl = detail?.let { waterOriginalValueMl(it) }
        return if (detail != null && createTime != null && volumeMl != null) {
            PenguinLifeWaterIncludedOrder(
                createTime = createTime,
                volumeMl = volumeMl,
                amountYuan = waterDetailAmountYuan(detail),
                machineName = itemFieldValue(item, KEY_MACHINE_NAME),
                goodsId = itemGoodsId(item),
            )
        } else {
            null
        }
    }

    /** 订单所属设备 goodsId（`tradeOrderItem[].goodsId`，水单取第一个）；缺失为 null。 */
    private fun itemGoodsId(item: JsonObject): String? =
        (item[KEY_TRADE_ORDER_ITEM] as? JsonArray)
            ?.mapNotNull { entry -> entry as? JsonObject }
            ?.firstNotNullOfOrNull { entry ->
                (entry[KEY_GOODS_ID] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            }

    /** 详情拉取：LRU 缓存 + 失败重试一次；重试后仍失败则抛出最后一次错误。 */
    private suspend fun fetchDetailWithRetry(orderId: String): JsonObject {
        detailCache.get(orderId)?.let { return it }
        var lastError: Throwable =
            PenguinLifeError.NetworkError(
                IllegalStateException("order/detail 无响应"),
            )
        repeat(PenguinLifeWaterPaging.DETAIL_RETRY + 1) {
            val result =
                remote.orderDetail(
                    fields = mapOf(PenguinLifeApiConfig.FIELD_ORDER_ID to orderId),
                )
            runCatching {
                val envelope = result.getOrThrow()
                envelope.requireSuccess()
                envelope.data as? JsonObject
                    ?: throw PenguinLifeError.Business(envelope.code, envelope.msg.orEmpty())
            }.fold(
                onSuccess = { detail ->
                    detailCache.put(orderId, detail)
                    return detail
                },
                onFailure = { error ->
                    lastError = error
                },
            )
        }
        throw lastError
    }

    private fun extractPageItems(envelope: PenguinLifeApiEnvelope): List<JsonObject> {
        val data = envelope.data as? JsonObject ?: return emptyList()
        return (data["items"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
    }

    private fun itemNavigationId(item: JsonObject): String? {
        val candidates = listOf(KEY_ID, KEY_ORDER_ID, KEY_ORDER_NO)
        candidates.forEach { key ->
            (item[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    private fun itemFieldValue(
        item: JsonObject,
        key: String,
    ): String? = (item[key] as? JsonPrimitive)?.content

    private companion object {
        const val KEY_ID = "id"
        const val KEY_ORDER_ID = "orderId"
        const val KEY_ORDER_NO = "orderNo"
        const val KEY_CREATE_TIME = "createTime"
        const val KEY_MACHINE_NAME = "machineName"
        const val KEY_TRADE_ORDER_ITEM = "tradeOrderItem"
        const val KEY_GOODS_ID = "goodsId"
    }
}

/** 饮水量：`waterUse.originalValue`（ml），缺失或 ≤0 视为无效订单。 */
internal fun waterOriginalValueMl(detail: JsonObject): Long? {
    val waterUse = detail["waterUse"] as? JsonObject ?: return null
    val raw = (waterUse["originalValue"] as? JsonPrimitive)?.content
    return raw?.toLongOrNull()?.takeIf { it > 0L }
}

/** 金额（元）= payPrice + tokenCoinDiscount；缺失按 0。 */
internal fun waterDetailAmountYuan(detail: JsonObject): BigDecimal =
    decimalFieldValue(detail, KEY_PAY_PRICE).add(decimalFieldValue(detail, KEY_TOKEN_COIN_DISCOUNT))

private fun decimalFieldValue(
    detail: JsonObject,
    key: String,
): BigDecimal =
    (detail[key] as? JsonPrimitive)
        ?.content
        ?.removePrefix("¥")
        ?.toBigDecimalOrNull()
        ?: BigDecimal.ZERO

private const val KEY_PAY_PRICE = "payPrice"
private const val KEY_TOKEN_COIN_DISCOUNT = "tokenCoinDiscount"
