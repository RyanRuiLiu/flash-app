package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.remote.PenguinLifeAfterPayCreatingDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeOrderRisk
import com.ryanliu.flash.penguinlife.remote.PenguinLifeOrderSyncDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWaterMsgSyncDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWaterSyncDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWaterUnlockDto
import com.ryanliu.flash.penguinlife.remote.decodeData
import com.ryanliu.flash.penguinlife.remote.decodeDataOrNull
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWaterSyncRepository")

/** 开停水 HTTP 仓库：unlock / msg 同步 / water 同步 / 结束 / 后付订单同步。 */
class PenguinLifeWaterSyncRepository(
    private val remote: PenguinLifeRemoteDataSource,
) {
    /** 开阀前预同步：data 缺失按失败（设备状态未知不放行）。 */
    suspend fun preSyncWater(skuId: String): Result<PenguinLifeWaterSyncSnapshot> =
        remote
            .goodsWaterSync(
                mapOf(PenguinLifeApiConfig.FIELD_SKU_ID to skuId),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeData<PenguinLifeWaterSyncDto>().toWaterSyncSnapshot()
            }

    /** unlock：skuId + promotions，经纬度走 OrderRisk 六头。 */
    suspend fun unlock(
        request: PenguinLifeWaterUnlockRequest,
    ): Result<PenguinLifeWaterUnlockSnapshot> =
        remote
            .goodsWaterUnlock(
                fields =
                    mapOf(
                        PenguinLifeApiConfig.FIELD_SKU_ID to request.skuId,
                        PenguinLifeApiConfig.FIELD_PROMOTIONS to request.promotionsJson,
                    ),
                risk =
                    PenguinLifeOrderRisk(
                        imei = request.imei,
                        lat = request.lat.toString(),
                        lng = request.lng.toString(),
                    ),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeDataOrNull<PenguinLifeWaterUnlockDto>()?.toWaterUnlockSnapshot()
                    ?: throw IllegalArgumentException("unlock data 缺少 msgId/orderNo")
            }

    /** 开阀指令回执轮询：data 可为 null（设备未上报）。 */
    suspend fun msgSync(msgId: String): Result<PenguinLifeWaterMsgSyncSnapshot?> =
        remote
            .machineMsgSync(
                mapOf(PenguinLifeApiConfig.FIELD_MSG_ID to msgId),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeDataOrNull<PenguinLifeWaterMsgSyncDto>()?.toWaterMsgSyncSnapshot()
            }

    /** 出水中轮询：data 可为 null（立即重试）。 */
    suspend fun waterSync(skuId: String): Result<PenguinLifeWaterSyncSnapshot?> =
        remote
            .goodsWaterSync(
                mapOf(PenguinLifeApiConfig.FIELD_SKU_ID to skuId),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeDataOrNull<PenguinLifeWaterSyncDto>()?.toWaterSyncSnapshot()
            }

    /** 结束用水：`data:true`，不强制解析。 */
    suspend fun endWater(goodsId: String): Result<Unit> =
        remote
            .goodsEndWater(
                mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
            }

    /** 后付订单进入 creating。 */
    suspend fun createAfterPay(orderNo: String): Result<PenguinLifeAfterPayCreatingSnapshot> =
        remote
            .orderAfterPayCreating(
                mapOf(PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeData<PenguinLifeAfterPayCreatingDto>().toAfterPayCreatingSnapshot()
            }

    /** 后付订单同步回执。 */
    suspend fun orderSync(
        orderNo: String,
        payType: String,
    ): Result<PenguinLifeOrderSyncSnapshot?> =
        remote
            .orderSync(
                mapOf(
                    PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo,
                    PenguinLifeApiConfig.FIELD_PAY_TYPE to payType,
                ),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeDataOrNull<PenguinLifeOrderSyncDto>()?.toOrderSyncSnapshot()
            }

    /** 开阀指令回执确认：轮询 msg/sync 至 ok 或开阀码；超时返回 false。 */
    suspend fun awaitMsgSyncAck(msgId: String): Boolean {
        val deadline = System.currentTimeMillis() + MSG_SYNC_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            msgSync(msgId).fold(
                onSuccess = { snapshot ->
                    if (snapshot != null && isMsgSyncSuccess(snapshot.state, snapshot.code)) {
                        return true
                    }
                },
                onFailure = { error ->
                    OperationTrace.failure(log, error, "msgSync 轮询失败")
                },
            )
            delay(MSG_SYNC_POLL_MS)
        }
        return false
    }

    private companion object {
        const val MSG_SYNC_POLL_MS = 1_000L
        const val MSG_SYNC_TIMEOUT_MS = 15_000L
    }
}

/** unlock 请求体（管线组装）。 */
data class PenguinLifeWaterUnlockRequest(
    val skuId: String,
    val imei: String,
    val lat: Double,
    val lng: Double,
    val promotionsJson: String,
)
