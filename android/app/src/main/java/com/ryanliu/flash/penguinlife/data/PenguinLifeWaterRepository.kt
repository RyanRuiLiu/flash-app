package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiEnvelope
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import java.math.BigDecimal
import java.time.ZoneId
import java.util.Collections
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 饮水订单分页拉取常量。 */
internal object PenguinLifeWaterPaging {
    const val PAGE_SIZE = 40
    const val MAX_PAGES = 20
    const val DETAIL_CONCURRENCY = 10
    const val DETAIL_CACHE_MAX_ENTRIES = 64
    const val DETAIL_RETRY = 1
}

/** 分页不完整异常：整次刷新失败，不写部分统计。 */
internal class PenguinLifeWaterPaginationIncomplete : Exception("饮水订单过多，无法完成摘要统计")

/**
 * 饮水今日/昨日统计仓库：order/list 分页 → order/detail 并发 → 窗口聚合。
 *
 * 分页未完成或任一详情最终失败时整次失败，不产生部分统计。
 */
class PenguinLifeWaterRepository(
    private val remote: PenguinLifeRemoteDataSource,
) {
    private val detailCache =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, JsonObject>(0, 0.75f, true) {
                override fun removeEldestEntry(
                    eldest: MutableMap.MutableEntry<String, JsonObject>,
                ): Boolean = size > PenguinLifeWaterPaging.DETAIL_CACHE_MAX_ENTRIES
            },
        )

    /** 清空内存中的详情缓存（登出时随会话一并清理）。 */
    fun clearCaches() {
        detailCache.clear()
    }

    /**
     * 刷新今日/昨日统计。
     */
    suspend fun refreshTodayYesterday(): Result<PenguinLifeWaterHomeStats> =
        runCatching {
            val boundaries = PenguinLifeWaterDayBoundaries(ZoneId.systemDefault())
            val listItems = paginateWaterOrders(boundaries)
            val candidates = filterCandidates(listItems, boundaries)
            val included = fetchIncludedOrders(candidates)
            aggregateWaterStats(included, boundaries)
        }

    /** 分页拉取饮水订单，直到覆盖昨日窗口或短页；超过上限整次失败。 */
    private suspend fun paginateWaterOrders(
        boundaries: PenguinLifeWaterDayBoundaries,
    ): List<JsonObject> {
        val items = mutableListOf<JsonObject>()
        val seenIds = mutableSetOf<String>()
        var page = 1
        while (page <= PenguinLifeWaterPaging.MAX_PAGES) {
            val envelope =
                fetchOrderListPage(page).getOrThrow()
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
            if (earliest != null && earliest.isBefore(boundaries.yesterdayStart)) {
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

    /** 过滤出 createTime 落在今天或昨天窗口的列表项。 */
    private fun filterCandidates(
        items: List<JsonObject>,
        boundaries: PenguinLifeWaterDayBoundaries,
    ): List<JsonObject> =
        items.filter { item ->
            val time =
                parseWaterCreateTime(itemFieldValue(item, KEY_CREATE_TIME))
                    ?: return@filter false
            time >= boundaries.yesterdayStart && time < boundaries.tomorrowStart
        }

    /** 并发拉取详情并解析订单；无效订单（无 id/时间/饮水量）剔除，详情最终失败则整次失败。 */
    private suspend fun fetchIncludedOrders(
        candidates: List<JsonObject>,
    ): List<PenguinLifeWaterIncludedOrder> =
        coroutineScope {
            val semaphore = Semaphore(PenguinLifeWaterPaging.DETAIL_CONCURRENCY)
            candidates
                .map { item ->
                    async {
                        semaphore.withPermit { fetchIncludedOrder(item) }
                    }
                }.awaitAll()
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
            )
        } else {
            null
        }
    }

    /** 详情拉取：LRU 缓存 + 失败重试一次；重试后仍失败则抛出最后一次错误。 */
    private suspend fun fetchDetailWithRetry(orderId: String): JsonObject {
        detailCache[orderId]?.let { return it }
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
                val detail =
                    envelope.data as? JsonObject
                        ?: throw PenguinLifeError.Business(envelope.code, envelope.msg.orEmpty())
                detailCache[orderId] = detail
                return detail
            }.onFailure { error ->
                lastError = error
            }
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
