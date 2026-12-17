package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.core.logging.OperationTrace
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherOrderList")

/**
 * `order/list` 单项的弱 schema 解析视图（洗衣机待支付/运行订单共用）。
 *
 * 与 `PenguinLifeFieldMap` 同语义：null 与空串区分，嵌套 `tradeOrderItem` 白名单抽取。
 */
internal class PenguinLifeWasherOrderListItem(
    val fields: Map<String, String?>,
    val tradeOrderItems: List<Map<String, String?>>,
) {
    fun field(key: String): String? = fields[key]

    fun intValue(key: String): Int? = fields[key]?.toIntOrNull()
}

/** 订单列表项的 goodsId 候选（`goodsId` 落在 `tradeOrderItem` 内）。 */
internal data class PenguinLifeWasherGoodsPick(
    val goodsId: String,
)

/** `order/list` 的 `data.list[]` 单项 → 弱 schema 视图；非对象丢弃。 */
internal fun JsonObject.toWasherOrderListItem(): PenguinLifeWasherOrderListItem? {
    val fields = entries.associate { (key, element) -> key to (element as? JsonPrimitive)?.content }
    val items =
        (this["tradeOrderItem"] as? JsonArray)
            ?.mapNotNull { entry -> entry as? JsonObject }
            ?.map { entry ->
                entry.entries.associate { (key, element) ->
                    key to
                        (element as? JsonPrimitive)?.content
                }
            }.orEmpty()
    return PenguinLifeWasherOrderListItem(fields = fields, tradeOrderItems = items)
}

/** `order/list` 响应 data 载荷 → 列表项视图；仅认 `list` 对象数组。 */
internal fun parseWasherOrderListItems(data: JsonElement?): List<PenguinLifeWasherOrderListItem> =
    (data as? JsonObject)
        ?.get("list")
        ?.let { list -> list as? JsonArray }
        ?.mapNotNull { element -> (element as? JsonObject)?.toWasherOrderListItem() }
        .orEmpty()

/** 订单导航 id：`id` → `orderId` → `orderNo` 第一个非空。 */
internal fun PenguinLifeWasherOrderListItem.navigationId(): String? =
    listOf("id", "orderId", "orderNo").firstNotNullOfOrNull { key ->
        field(key)?.takeIf { it.isNotBlank() }
    }

/** 订单项内全部 goodsId 候选。 */
internal fun PenguinLifeWasherOrderListItem.goodsPicks(): List<PenguinLifeWasherGoodsPick> =
    tradeOrderItems.mapNotNull { item ->
        item["goodsId"]?.trim()?.takeIf { it.isNotBlank() }?.let { PenguinLifeWasherGoodsPick(it) }
    }

/** 服务端 `order/list` 中当前用户正在使用的洗衣机订单摘要。 */
data class PenguinLifeWasherRunningOrder(
    val goodsId: String,
    val orderNo: String,
    val orderId: String?,
    val completeTimeEpochMs: Long?,
    /** 故障展示原文（`trade/device/find_fault` 的 faultDesc，如「门锁异常」）；无故障为 null。 */
    val faultText: String? = null,
    val machineFunctionName: String?,
    val markMinutes: Int?,
    val payPrice: String?,
)

/** 从订单列表项映射正在使用的洗衣机订单；状态不是使用中或 goodsId 不匹配时返回 null。 */
internal fun PenguinLifeWasherOrderListItem.toWasherRunningOrder(
    goodsIds: Set<String>,
): PenguinLifeWasherRunningOrder? {
    val goodsId = goodsPicks().map { pick -> pick.goodsId }.firstOrNull { id -> id in goodsIds }
    val orderId = navigationId()?.takeIf { it.isNotBlank() }
    if (intValue("orderStatus") != PenguinLifeWasherOrderStatus.RUNNING ||
        goodsId == null ||
        orderId == null
    ) {
        return null
    }
    return PenguinLifeWasherRunningOrder(
        goodsId = goodsId,
        orderNo = field("orderNo") ?: orderId,
        orderId = orderId,
        completeTimeEpochMs = null,
        machineFunctionName = field("machineFunctionName"),
        markMinutes = intValue("markMinutes"),
        payPrice = field("payPrice"),
    )
}

/** 从订单详情快照映射正在使用的洗衣机订单（登记订单路径）；状态不是使用中时返回 null。 */
internal fun PenguinLifeWasherOrderSnapshot.toWasherRunningOrder(
    goodsId: String,
): PenguinLifeWasherRunningOrder? {
    if (orderStatus != PenguinLifeWasherOrderStatus.RUNNING) {
        return null
    }
    return PenguinLifeWasherRunningOrder(
        goodsId = goodsId,
        orderNo = orderNo,
        orderId = orderId,
        completeTimeEpochMs = penguinLifeWasherParseCompleteTime(completeTime),
        machineFunctionName = machineFunctionName,
        markMinutes = markMinutes,
        payPrice = payPrice,
    )
}

/** 用 `order/detail` 的真实完成时间（机器回报，可能长于标记时长）补齐倒计时；失败保持 null，卡片回退「使用中」。 */
internal suspend fun PenguinLifeWasherRunningOrder.withServerCompleteTime(
    fetchDetail: suspend (String) -> Result<PenguinLifeWasherOrderSnapshot>,
): PenguinLifeWasherRunningOrder =
    orderId
        ?.let { orderId -> fetchDetail(orderId) }
        ?.onFailure { error -> OperationTrace.failure(log, error, "订单详情获取失败，倒计时回退标记时长") }
        ?.getOrNull()
        ?.let { detail -> penguinLifeWasherParseCompleteTime(detail.completeTime) }
        ?.let { completeTime -> copy(completeTimeEpochMs = completeTime) }
        ?: this

/** 用 `trade/device/find_fault`（按订单实时判定）补齐故障展示原文；官方语义为 `ifFault` 判定。 */
internal suspend fun PenguinLifeWasherRunningOrder.withFaultText(
    fetchFault: suspend (String) -> String?,
): PenguinLifeWasherRunningOrder = copy(faultText = fetchFault(orderNo))
