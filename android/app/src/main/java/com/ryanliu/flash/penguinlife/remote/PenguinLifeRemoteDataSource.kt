package com.ryanliu.flash.penguinlife.remote

import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * 胖乖生活远端数据源：Retrofit 端点薄封装。
 *
 * 统一职责：body token 自动附加（调用方已传不覆盖；支付链截取模式经 tokenOverride
 * 覆盖）与传输错误包装（所有非取消异常 → [Result.failure]，含 Retrofit 对非 2xx 的
 * HttpException 与解析异常）。
 */
@Suppress("TooManyFunctions")
class PenguinLifeRemoteDataSource(
    private val api: PenguinLifeApiService,
    private val sessionHolder: PenguinLifeSessionHolder,
) {
    suspend fun sendCode(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.sendCode(withToken(fields)) }

    suspend fun userReg(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userReg(withToken(fields)) }

    suspend fun userInfo(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userInfo(withToken(fields)) }

    suspend fun userBalance(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userBalance(withToken(fields)) }

    suspend fun userRelease(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userRelease(withToken(fields)) }

    suspend fun orderList(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.orderList(withToken(fields)) }

    suspend fun orderDetail(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.orderDetail(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun goodsNormalDetails(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.goodsNormalDetails(withToken(fields)) }

    suspend fun goodsNormalSkus(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.goodsNormalSkus(withToken(fields)) }

    suspend fun shopOutlineV2(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.shopOutlineV2(withToken(fields)) }

    suspend fun checkUserIsRisk(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.checkUserIsRisk(withToken(fields)) }

    suspend fun isCheckLocation(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.isCheckLocation(withToken(fields)) }

    suspend fun afterPay(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.afterPay(withToken(fields)) }

    suspend fun addUserAfterPayChannel(
        fields: Map<String, String>,
    ): Result<PenguinLifeApiEnvelope> = call { api.addUserAfterPayChannel(withToken(fields)) }

    suspend fun goodsScanV2(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.goodsScanV2(withToken(fields)) }

    suspend fun goodsWaterUnlock(
        fields: Map<String, String>,
        risk: PenguinLifeOrderRisk,
    ): Result<PenguinLifeApiEnvelope> = call { api.goodsWaterUnlock(withToken(fields), risk) }

    suspend fun machineMsgSync(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.machineMsgSync(withToken(fields)) }

    suspend fun goodsWaterSync(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.goodsWaterSync(withToken(fields)) }

    suspend fun goodsEndWater(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.goodsEndWater(withToken(fields)) }

    suspend fun orderAfterPayCreating(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.orderAfterPayCreating(withToken(fields)) }

    suspend fun orderSync(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.orderSync(withToken(fields)) }

    suspend fun goodsAttachListV3(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.goodsAttachListV3(withToken(fields)) }

    suspend fun tradePreviewV4(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.tradePreviewV4(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun tradeCreate(
        fields: Map<String, String>,
        risk: PenguinLifeOrderRisk,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.tradeCreate(withToken(fields, tokenOverride), risk, tokenOverride) }

    suspend fun payChannelPrePay(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.payChannelPrePay(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun payChannelAgainPay(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.payChannelAgainPay(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun payUnifyPrepay(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.payUnifyPrepay(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun payUnifyPay(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.payUnifyPay(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun orderPayStatus(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.orderPayStatus(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun machineSync(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.machineSync(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun machineDeviceIsStart(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.machineDeviceIsStart(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun tradeCombineDetail(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.tradeCombineDetail(withToken(fields, tokenOverride), tokenOverride) }

    suspend fun tradeCheckDeviceStatus(
        fields: Map<String, String>,
    ): Result<PenguinLifeApiEnvelope> = call { api.tradeCheckDeviceStatus(withToken(fields)) }

    suspend fun tradeDeviceFindFault(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Result<PenguinLifeApiEnvelope> =
        call { api.tradeDeviceFindFault(withToken(fields, tokenOverride), tokenOverride) }

    private suspend fun call(
        block: suspend () -> PenguinLifeApiEnvelope,
    ): Result<PenguinLifeApiEnvelope> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            Result.failure(error)
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: SerializationException) {
            Result.failure(error)
        } catch (error: IllegalStateException) {
            Result.failure(error)
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        }

    private fun withToken(
        fields: Map<String, String>,
        tokenOverride: PenguinLifeTokenOverride? = null,
    ): Map<String, String> {
        val token = tokenOverride?.token ?: sessionHolder.session.token
        return if (token.isNotBlank() && PenguinLifeApiConfig.HEADER_TOKEN !in fields) {
            fields + (PenguinLifeApiConfig.HEADER_TOKEN to token)
        } else {
            fields
        }
    }
}
