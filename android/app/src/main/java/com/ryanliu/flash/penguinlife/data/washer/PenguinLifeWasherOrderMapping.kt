package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherCombineDetailDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherCombineOrderDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherCreateDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherHealthDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherOrderDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherPayChannelDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherPrePayDto
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherOrderMapping")

/** `trade/create` → 建单结果。 */
internal fun PenguinLifeWasherCreateDto.toWasherCreatedOrder(): PenguinLifeWasherCreatedOrder =
    PenguinLifeWasherCreatedOrder(
        tradeType = tradeType,
        tradeNo = tradeNo,
        orderId = orderId,
        combineNo = combineNo,
        subOrders =
            tradeCreateResultDtos.map { subOrder ->
                PenguinLifeWasherSubOrder(
                    tradeType = subOrder.tradeType,
                    tradeNo = subOrder.tradeNo,
                    orderId = subOrder.orderId,
                )
            },
    )

/** `trade/combine/detail` → 组合单领域快照。 */
internal fun PenguinLifeWasherCombineDetailDto.toCombineDetail(
    combineNo: String,
): PenguinLifeWasherCombineDetail {
    val snapshots = tradeOrders.map { order -> order.toSnapshot() }
    val washerOrder =
        snapshots.firstOrNull { snapshot ->
            PenguinLifeApiConfig.CATEGORY_CODE_WASHER in snapshot.itemCategories
        }
    return PenguinLifeWasherCombineDetail(
        combineNo = combineNo,
        washerOrder = washerOrder,
        addonOrders = snapshots.filterNot { snapshot -> snapshot.orderNo == washerOrder?.orderNo },
    )
}

private fun PenguinLifeWasherCombineOrderDto.toSnapshot(): PenguinLifeWasherOrderSnapshot =
    PenguinLifeWasherOrderSnapshot(
        orderNo = orderNo,
        orderId = orderNo,
        orderType = orderType,
        orderStatus = oldOrder?.orderStatus ?: status,
        completeTime =
            tradeOrderItems
                .firstNotNullOfOrNull { item ->
                    item.compleTime?.trim()?.takeIf { text -> text.isNotEmpty() }
                },
        machineFunctionName = tradeOrderItems.firstNotNullOfOrNull { item -> item.skuName },
        markMinutes =
            tradeOrderItems.firstNotNullOfOrNull { item ->
                item.skuInfo.markMinutesFromSkuInfo()
            },
        payPrice = realPrice ?: tradeOrderItems.firstNotNullOfOrNull { item -> item.realPrice },
        itemCategories = tradeOrderItems.mapNotNull { item -> item.goodsCategory },
    )

/** `order/detail` → 运行快照。 */
internal fun PenguinLifeWasherOrderDto.toOrderSnapshot(): PenguinLifeWasherOrderSnapshot {
    val resolvedId = id?.trim()?.takeIf { text -> text.isNotEmpty() }
    val resolvedOrderNo = orderNo?.trim()?.takeIf { text -> text.isNotEmpty() } ?: resolvedId ?: ""
    val resolvedCompleteTime =
        completeTime?.trim()?.takeIf { text -> text.isNotEmpty() }
            ?: tradeOrderItem.firstNotNullOfOrNull { item ->
                item.compleTime?.trim()?.takeIf { text -> text.isNotEmpty() }
            }
    return PenguinLifeWasherOrderSnapshot(
        orderNo = resolvedOrderNo,
        orderId = resolvedId ?: resolvedOrderNo.takeIf { text -> text.isNotEmpty() },
        orderType = orderType,
        orderStatus = orderStatus,
        completeTime = resolvedCompleteTime,
        machineFunctionName = machineFunctionName,
        markMinutes = markMinutes,
        payPrice = payPrice,
        itemCategories = tradeOrderItem.mapNotNull { item -> item.goodsCategory },
    )
}

/** `payChannelRoute` 渠道。 */
internal fun PenguinLifeWasherPayChannelDto.toPayChannel(): PenguinLifeWasherPayChannel =
    PenguinLifeWasherPayChannel(
        method = method,
        methodName = methodName,
        defaultFlag = defaultFlag,
        useStatus = useStatus,
        sort = sort,
    )

/** `pay/unify/prePay` → 预支付。 */
internal fun PenguinLifeWasherPrePayDto.toPrePay(): PenguinLifeWasherPrePay =
    PenguinLifeWasherPrePay(
        exist = exist,
        prepayParam = prepayParam,
        payTypeList = payTypeList,
        payNo = payNo,
        gateway = gateway,
    )

/** `trade/check_device_status` → 设备健康。 */
internal fun PenguinLifeWasherHealthDto.toHealth(): PenguinLifeWasherHealth =
    PenguinLifeWasherHealth(
        msgId = msgId,
        health = health,
        faultDesc = faultDesc,
    )

/** skuInfo 可能是内联对象或 JSON 字符串，统一提取 markMinutes。 */
internal fun kotlinx.serialization.json.JsonElement?.markMinutesFromSkuInfo(): Int? =
    when (this) {
        is kotlinx.serialization.json.JsonObject -> {
            (this["markMinutes"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content
                ?.toIntOrNull()
        }

        is kotlinx.serialization.json.JsonPrimitive -> {
            content
                .let { text ->
                    runCatching {
                        PenguinLifeJson
                            .decodeFromString(
                                MarkMinutesDto.serializer(),
                                text,
                            ).markMinutes
                    }.onFailure { error ->
                        OperationTrace.failure(log, error, "skuInfo markMinutes 解析失败")
                    }.getOrNull()
                }
        }

        else -> {
            null
        }
    }

@kotlinx.serialization.Serializable
private data class MarkMinutesDto(
    val markMinutes: Int? = null,
)
