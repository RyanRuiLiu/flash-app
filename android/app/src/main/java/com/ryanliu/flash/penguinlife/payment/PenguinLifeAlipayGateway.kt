package com.ryanliu.flash.penguinlife.payment

import android.app.Activity
import com.alipay.sdk.app.PayTask
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** 支付宝 SDK 网关；`payV2` 必须在 IO 线程调用。 */
@Singleton
internal class PenguinLifeAlipayGateway
    @Inject
    constructor() :
    PenguinLifeWasherPaymentGateway {
        override suspend fun pay(
            activity: Activity?,
            orderInfo: String,
        ): PenguinLifeWasherPaymentResult =
            withContext(Dispatchers.IO) {
                val target =
                    activity
                        ?: return@withContext PenguinLifeWasherPaymentResult.Failed(
                            "支付页面不可用",
                        )
                if (orderInfo.isBlank()) {
                    return@withContext PenguinLifeWasherPaymentResult.Failed("支付参数为空")
                }
                val result =
                    runCatching { PayTask(target).payV2(orderInfo, true) }
                        .getOrElse { error ->
                            Timber.w(error, "支付宝 SDK 调用失败")
                            return@withContext PenguinLifeWasherPaymentResult.Failed(error.message)
                        }
                parseAlipayMapResult(result)
            }
    }

/** 解析 `PayTask.payV2` 返回的 Map。 */
internal fun parseAlipayMapResult(result: Map<String, String>?): PenguinLifeWasherPaymentResult =
    parseAlipayStatus(
        status = result?.get(FIELD_RESULT_STATUS),
        memo = result?.get(FIELD_MEMO),
    )

/** 解析支付宝 SDK 原始结果字符串（测试用）。 */
internal fun parseAlipayResult(raw: String?): PenguinLifeWasherPaymentResult =
    parseAlipayStatus(
        status = extractField(raw, FIELD_RESULT_STATUS),
        memo = extractField(raw, FIELD_MEMO),
    )

private fun parseAlipayStatus(
    status: String?,
    memo: String?,
): PenguinLifeWasherPaymentResult =
    when (status) {
        STATUS_SUCCESS -> PenguinLifeWasherPaymentResult.Success
        STATUS_CANCELLED -> PenguinLifeWasherPaymentResult.Cancelled
        else -> PenguinLifeWasherPaymentResult.Failed(memo?.takeIf { it.isNotBlank() })
    }

private fun extractField(
    raw: String?,
    field: String,
): String? =
    raw
        ?.takeIf { text -> text.isNotBlank() }
        ?.let { text -> Regex("""$field=\{([^}]*)\}""").find(text) }
        ?.groupValues
        ?.getOrNull(1)

private const val FIELD_RESULT_STATUS = "resultStatus"
private const val FIELD_MEMO = "memo"
private const val STATUS_SUCCESS = "9000"
private const val STATUS_CANCELLED = "6001"
