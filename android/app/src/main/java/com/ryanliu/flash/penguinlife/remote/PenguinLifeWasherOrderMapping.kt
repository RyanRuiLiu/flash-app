package com.ryanliu.flash.penguinlife.remote

import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherCombineDetail
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherCreatedOrder
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherHealth
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherOrderSnapshot
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPayChannel
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPrePay
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSubOrder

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

/**
 * 从组合单子订单中找洗衣机订单：以 combine detail 的 `goodsCategory == "00"` 为准。
 */
internal fun PenguinLifeWasherCreateDto.washerSubOrder(
    combineDetail: PenguinLifeWasherCombineDetailDto?,
): PenguinLifeWasherSubOrderDto? {
    val washerOrderNos =
        combineDetail
            ?.tradeOrders
            ?.filter { order -> order.tradeOrderItems.any { item -> item.goodsCategory == "00" } }
            ?.map { order -> order.orderNo }
            ?.toSet()
            .orEmpty()
    if (washerOrderNos.isEmpty()) {
        return null
    }
    return tradeCreateResultDtos.firstOrNull { subOrder ->
        subOrder.orderId in washerOrderNos || subOrder.tradeNo in washerOrderNos
    }
}

/** `trade/combine/detail` → 组合单领域快照。 */
internal fun PenguinLifeWasherCombineDetailDto.toCombineDetail(
    combineNo: String,
): PenguinLifeWasherCombineDetail {
    val snapshots = tradeOrders.map { order -> order.toSnapshot() }
    val washerOrder = snapshots.firstOrNull { snapshot -> "00" in snapshot.itemCategories }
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
        completeTime = tradeOrderItems.firstNotNullOfOrNull { item -> item.compleTime },
        machineFunctionName = tradeOrderItems.firstNotNullOfOrNull { item -> item.skuName },
        markMinutes =
            tradeOrderItems.firstNotNullOfOrNull { item ->
                item.skuInfo.markMinutesFromSkuInfo()
            },
        payPrice = realPrice ?: tradeOrderItems.firstNotNullOfOrNull { item -> item.realPrice },
        itemCategories = tradeOrderItems.mapNotNull { item -> item.goodsCategory },
    )

/** `order/detail` → 运行快照。 */
internal fun PenguinLifeWasherOrderDto.toOrderSnapshot(): PenguinLifeWasherOrderSnapshot =
    PenguinLifeWasherOrderSnapshot(
        orderNo = orderNo ?: id.orEmpty(),
        orderId = id ?: orderNo,
        orderType = orderType,
        orderStatus = orderStatus,
        completeTime = completeTime,
        machineFunctionName = machineFunctionName,
        markMinutes = markMinutes,
        payPrice = payPrice,
        itemCategories = tradeOrderItem.mapNotNull { item -> item.goodsCategory },
    )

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
private fun kotlinx.serialization.json.JsonElement?.markMinutesFromSkuInfo(): Int? =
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
                    }
                }.getOrNull()
        }

        else -> {
            null
        }
    }

@kotlinx.serialization.Serializable
private data class MarkMinutesDto(
    val markMinutes: Int? = null,
)
