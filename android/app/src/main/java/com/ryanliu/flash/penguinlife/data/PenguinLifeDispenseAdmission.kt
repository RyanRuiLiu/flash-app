package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.core.logging.OperationTrace
import kotlin.coroutines.cancellation.CancellationException
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeDispenseAdmission")

/** 设备会话准入成功后的事实数据（details + skus + 店铺轮廓 + 入口预同步）。 */
data class PenguinLifeDeviceSessionFacts(
    val goodsId: String,
    val displayName: String,
    val billingRate: String?,
    val flowmeter: Int?,
    val skuId: String,
    val imei: String,
    val orgId: Long,
    val shopId: String,
    val lat: Double,
    val lng: Double,
    val usePointsDiscount: Boolean,
    val admissionMode: PenguinLifeWaterAdmissionMode,
)

/** 饮水后付入口分支：workStatus 区分自己的未结束会话与空闲。 */
enum class PenguinLifeWaterAdmissionMode {
    /** 入口 water/sync 无会话：走完整开阀链。 */
    Fresh,

    /** 入口 water/sync workStatus=2：自己的未结束会话，跳过开阀直接进入 Running 轮询。 */
    Resume,
}

/** 准入被拦截（设备硬不可用 / 他用忙碌 / 资料缺失）。 */
internal class PenguinLifeAdmissionBlockedException(
    override val message: String,
) : Exception()

/** details 内可校验的后付身份。 */
data class PenguinLifeWaterAdmissionIdentity(
    val orgId: Long,
    val imei: String,
    val shopId: String,
)

internal object PenguinLifeAdmissionConstants {
    const val WORK_STATUS_RESUME = 2
    const val WORK_STATUS_BUSY = 3
    const val FALLBACK_COORDINATE = 0.0
}

/** 店铺轮廓经纬度；缺失或失败回退 0.0（风险头仍需数值）。 */
internal suspend fun resolveOutlineCoordinates(
    deviceRepository: PenguinLifeDeviceRepository,
    orgId: Long,
    goodsId: String,
): Pair<Double, Double> =
    deviceRepository.fetchShopOutline(orgId = orgId, goodsId = goodsId).fold(
        onSuccess = { outline ->
            val lat = outline.lat
            val lng = outline.lng
            if (lat == null || lng == null) {
                PenguinLifeAdmissionConstants.FALLBACK_COORDINATE to
                    PenguinLifeAdmissionConstants.FALLBACK_COORDINATE
            } else {
                lat to lng
            }
        },
        onFailure = { error ->
            if (error is CancellationException) {
                throw error
            }
            OperationTrace.failure(log, error, "店铺轮廓获取失败，回退零坐标")
            PenguinLifeAdmissionConstants.FALLBACK_COORDINATE to
                PenguinLifeAdmissionConstants.FALLBACK_COORDINATE
        },
    )

/**
 * 入口 water/sync：官方区分自己的会话与他人忙碌。
 *
 * | workStatus | 含义 | 行为 |
 * |------------|------|------|
 * | `2` | 自己的未结束用水 | Resume（跳过开阀 5–11） |
 * | `3` | 设备工作中（非本会话可续） | 拦截「设备工作中」 |
 * | 其它 | 空闲可开阀 | Fresh |
 */
internal suspend fun resolveWaterAdmissionMode(
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    skuId: String,
): Result<PenguinLifeWaterAdmissionMode> =
    waterSyncRepository.preSyncWater(skuId).fold(
        onSuccess = { sync ->
            when (sync.workStatus) {
                PenguinLifeAdmissionConstants.WORK_STATUS_RESUME -> {
                    Result.success(PenguinLifeWaterAdmissionMode.Resume)
                }

                PenguinLifeAdmissionConstants.WORK_STATUS_BUSY -> {
                    Result.failure(
                        PenguinLifeAdmissionBlockedException(ADMISSION_BUSY_MESSAGE),
                    )
                }

                else -> {
                    Result.success(PenguinLifeWaterAdmissionMode.Fresh)
                }
            }
        },
        onFailure = { Result.failure(it) },
    )

private const val ADMISSION_BUSY_MESSAGE = "设备工作中"

/** 后付身份校验：payment=after 且 orgId/imei/shopId 齐全。 */
internal fun validateAfterPaymentIdentity(
    snapshot: PenguinLifeGoodsDetailSnapshot,
): Result<PenguinLifeWaterAdmissionIdentity> {
    val validationError =
        when {
            snapshot.payment != "after" -> VALIDATION_PAYMENT_NOT_AFTER
            snapshot.orgId?.toLongOrNull() == null -> VALIDATION_MISSING_ORG_ID
            snapshot.imei?.trim().isNullOrEmpty() -> VALIDATION_MISSING_IMEI
            snapshot.shopId?.trim().isNullOrEmpty() -> VALIDATION_MISSING_SHOP_ID
            else -> null
        }
    if (validationError != null) {
        return Result.failure(PenguinLifeAdmissionBlockedException(validationError))
    }
    return Result.success(
        PenguinLifeWaterAdmissionIdentity(
            orgId = snapshot.orgId!!.toLong(),
            imei = snapshot.imei!!.trim(),
            shopId = snapshot.shopId!!.trim(),
        ),
    )
}

/** 组装会话事实（不按本地相位拦截：自己 Running 时重复触发走 Resume/幂等）。 */
internal fun buildSessionFacts(
    snapshot: PenguinLifeGoodsDetailSnapshot,
    sku: PenguinLifeGoodsSkuSnapshot,
    identity: PenguinLifeWaterAdmissionIdentity,
    lat: Double,
    lng: Double,
    usePointsDiscount: Boolean,
    admissionMode: PenguinLifeWaterAdmissionMode,
): PenguinLifeDeviceSessionFacts =
    PenguinLifeDeviceSessionFacts(
        goodsId = snapshot.goodsId,
        displayName = snapshot.name.orEmpty(),
        billingRate = sku.billingRate,
        flowmeter = snapshot.flowmeter,
        skuId = sku.skuId,
        imei = identity.imei,
        orgId = identity.orgId,
        shopId = identity.shopId,
        lat = lat,
        lng = lng,
        usePointsDiscount = usePointsDiscount,
        admissionMode = admissionMode,
    )

/** Fresh 且 details 软占用：他用（非 Resume）→ 拦截。 */
internal fun blockFreshIfSoftInUse(
    snapshot: PenguinLifeGoodsDetailSnapshot,
    admissionMode: PenguinLifeWaterAdmissionMode,
): Result<Unit> {
    if (admissionMode != PenguinLifeWaterAdmissionMode.Fresh) {
        return Result.success(Unit)
    }
    val softMessage = snapshot.softInUseMessage()
    return if (softMessage == null) {
        Result.success(Unit)
    } else {
        Result.failure(PenguinLifeAdmissionBlockedException(softMessage))
    }
}

private const val VALIDATION_PAYMENT_NOT_AFTER = "该设备不支持后付开阀"
private const val VALIDATION_MISSING_ORG_ID = "无法获取店铺信息，暂不能开阀"
private const val VALIDATION_MISSING_IMEI = "无法获取设备编号，暂不能开阀"
private const val VALIDATION_MISSING_SHOP_ID = "无法获取店铺编号，暂不能开阀"

/** 非饮水机设备（开阀准入与扫码页共用）。 */
internal const val UNSUPPORTED_DEVICE_TYPE = "暂不支持该设备类型"

/** 完整准入（details → 分路 → 身份 → sku → 轮廓 → 预同步 → 软占用 → 组装事实）。 */
internal suspend fun runDispenseAdmission(
    deviceRepository: PenguinLifeDeviceRepository,
    waterSyncRepository: PenguinLifeWaterSyncRepository,
    device: PenguinLifeDevice,
    usePointsDiscount: Boolean,
): Result<PenguinLifeDeviceSessionFacts> =
    runCatching {
        val snapshot = deviceRepository.fetchGoodsDetail(device.goodsId).getOrThrow()
        if (!snapshot.isWaterDispenser()) {
            throw PenguinLifeAdmissionBlockedException(UNSUPPORTED_DEVICE_TYPE)
        }
        val route = snapshot.resolveGoodsRoute()
        if (route is PenguinLifeDeviceGoodsRoute.BlockedTip) {
            throw PenguinLifeAdmissionBlockedException(route.message)
        }
        val identity = validateAfterPaymentIdentity(snapshot).getOrThrow()
        val sku = deviceRepository.fetchWaterSku(device.goodsId).getOrThrow()
        val coordinates =
            resolveOutlineCoordinates(
                deviceRepository = deviceRepository,
                orgId = identity.orgId,
                goodsId = device.goodsId,
            )
        val admissionMode = resolveWaterAdmissionMode(waterSyncRepository, sku.skuId).getOrThrow()
        blockFreshIfSoftInUse(snapshot, admissionMode).getOrThrow()
        buildSessionFacts(
            snapshot = snapshot,
            sku = sku,
            identity = identity,
            lat = coordinates.first,
            lng = coordinates.second,
            usePointsDiscount = usePointsDiscount,
            admissionMode = admissionMode,
        )
    }.onFailure { error ->
        // CancellationException 必须向上传播：取消不应被伪装成准入失败。
        if (error is CancellationException) {
            throw error
        }
    }
