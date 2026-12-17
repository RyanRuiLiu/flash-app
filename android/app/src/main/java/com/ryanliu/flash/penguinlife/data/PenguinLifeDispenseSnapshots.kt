package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.remote.PenguinLifeAfterPayCreatingDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeGoodsDetailDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeGoodsSkuDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeOrderSyncDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeShopOutlineDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWaterMsgSyncDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWaterSyncDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWaterUnlockDto
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeDispenseSnapshots")

/** `goods/normal/details` 开阀前快照。 */
data class PenguinLifeGoodsDetailSnapshot(
    val goodsId: String,
    val name: String?,
    val imei: String?,
    val orgId: String?,
    val shopId: String?,
    val deviceErrorCode: String?,
    val deviceErrorMsg: String?,
    val categoryCode: String?,
    val payment: String?,
    val supportAppUserFinish: Boolean,
    val flowmeter: Int?,
)

/** `goods/normal/skus` 选定饮水 SKU 快照。 */
data class PenguinLifeGoodsSkuSnapshot(
    val goodsId: String,
    val skuId: String,
    val name: String?,
    val billingRate: String?,
)

/** `shop/outline/v2` 快照：开阀 risk 头经纬度。 */
data class PenguinLifeShopOutlineSnapshot(
    val lat: Double?,
    val lng: Double?,
)

/** `goods/water/unlock` 快照。 */
data class PenguinLifeWaterUnlockSnapshot(
    val msgId: String,
    val orderNo: String,
)

/** `machine/msg/sync` 快照。 */
data class PenguinLifeWaterMsgSyncSnapshot(
    val state: String?,
    val code: String?,
)

/** `goods/water/sync` 快照。 */
data class PenguinLifeWaterSyncSnapshot(
    val status: Int?,
    val workStatus: Int?,
    val amount: String?,
    val identify: String?,
)

/** `order/afterPay/creating` 快照。 */
data class PenguinLifeAfterPayCreatingSnapshot(
    val orderId: String,
    val orderNo: String,
    val orderStatus: Int,
    val payType: String,
)

/** `order/sync` 快照。 */
data class PenguinLifeOrderSyncSnapshot(
    val code: String,
    val messageId: String,
)

/** 静默后付准备产物：unlock promotions 第三项的积分取值。 */
internal data class PenguinLifeWaterQuietPrepOutcome(
    val usePointsInPromotions: Boolean,
)

/** 饮水 SKU 选型：`feature` 含「饮水」优先，否则首项。 */
internal fun List<PenguinLifeGoodsSkuDto>.selectWaterSkuItem(): PenguinLifeGoodsSkuDto =
    firstOrNull { dto -> dto.feature?.contains(WATER_FEATURE_KEYWORD) == true } ?: first()

private const val WATER_FEATURE_KEYWORD = "饮水"

@Serializable
private data class PenguinLifeGoodsSkuExtAttrDto(
    val flowmeter: Int? = null,
    val level: List<Level>? = null,
) {
    @Serializable
    data class Level(
        val price: String? = null,
    )
}

/** 解析详情 `extAttr.flowmeter`：`1` 为流量计（元/L），否则元/秒。 */
internal fun String?.parseGoodsDetailFlowmeter(): Int? {
    val raw = this?.trim().orEmpty()
    if (raw.isEmpty()) {
        return null
    }
    return runCatching {
        json.decodeFromString<PenguinLifeGoodsSkuExtAttrDto>(raw).flowmeter
    }.onFailure { error -> OperationTrace.failure(log, error, "商品详情 flowmeter 解析失败") }
        .getOrNull()
}

/** 解析 `skus[].extAttr.level[0].price`；缺省为 null。 */
internal fun String?.parseSkuBillingRate(): String? {
    val raw = this?.trim().orEmpty()
    if (raw.isEmpty()) {
        return null
    }
    return runCatching {
        json
            .decodeFromString<PenguinLifeGoodsSkuExtAttrDto>(raw)
            .level
            ?.firstOrNull()
            ?.price
    }.onFailure { error -> OperationTrace.failure(log, error, "SKU 价格解析失败") }
        .getOrNull()
}

private val json = PenguinLifeJson

internal fun PenguinLifeGoodsDetailDto.toGoodsDetailSnapshot(): PenguinLifeGoodsDetailSnapshot =
    PenguinLifeGoodsDetailSnapshot(
        goodsId = goodsId.toString(),
        name = name,
        imei = imei,
        orgId = orgId?.toString(),
        shopId = shopId,
        deviceErrorCode = deviceErrorCode,
        deviceErrorMsg = deviceErrorMsg,
        categoryCode = categoryCode,
        payment = payment,
        supportAppUserFinish = supportAppUserFinish,
        flowmeter = extAttr.parseGoodsDetailFlowmeter(),
    )

internal fun PenguinLifeGoodsSkuDto.toGoodsSkuSnapshot(
    goodsId: String,
): PenguinLifeGoodsSkuSnapshot =
    PenguinLifeGoodsSkuSnapshot(
        goodsId = goodsId,
        skuId = skuId.toString(),
        name = name,
        billingRate = extAttr.parseSkuBillingRate(),
    )

internal fun PenguinLifeShopOutlineDto.toShopOutlineSnapshot(): PenguinLifeShopOutlineSnapshot =
    PenguinLifeShopOutlineSnapshot(
        lat = lat,
        lng = lng,
    )

internal fun PenguinLifeWaterUnlockDto.toWaterUnlockSnapshot(): PenguinLifeWaterUnlockSnapshot {
    val resolvedMsgId = msgId?.trim().orEmpty()
    val resolvedOrderNo = orderNo?.trim().orEmpty()
    require(resolvedMsgId.isNotEmpty() && resolvedOrderNo.isNotEmpty()) {
        "unlock data 缺少 msgId/orderNo"
    }
    return PenguinLifeWaterUnlockSnapshot(
        msgId = resolvedMsgId,
        orderNo = resolvedOrderNo,
    )
}

internal fun PenguinLifeWaterMsgSyncDto.toWaterMsgSyncSnapshot(): PenguinLifeWaterMsgSyncSnapshot =
    PenguinLifeWaterMsgSyncSnapshot(
        state = state,
        code = code,
    )

internal fun PenguinLifeWaterSyncDto.toWaterSyncSnapshot(): PenguinLifeWaterSyncSnapshot =
    PenguinLifeWaterSyncSnapshot(
        status = status,
        workStatus = workStatus,
        amount = amount,
        identify = identify,
    )

internal fun PenguinLifeAfterPayCreatingDto.toAfterPayCreatingSnapshot():
    PenguinLifeAfterPayCreatingSnapshot =
    PenguinLifeAfterPayCreatingSnapshot(
        orderId = orderId.orEmpty(),
        orderNo = orderNo.orEmpty(),
        orderStatus = orderStatus ?: 0,
        payType = payType.orEmpty(),
    )

internal fun PenguinLifeOrderSyncDto.toOrderSyncSnapshot(): PenguinLifeOrderSyncSnapshot =
    PenguinLifeOrderSyncSnapshot(
        code = code.orEmpty(),
        messageId = messageId.orEmpty(),
    )
