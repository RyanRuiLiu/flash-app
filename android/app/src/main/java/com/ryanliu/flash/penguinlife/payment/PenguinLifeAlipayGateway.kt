package com.ryanliu.flash.penguinlife.payment

import android.app.Activity
import com.alipay.sdk.app.PayTask
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.data.NETWORK_FAILURE_MESSAGE
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeAlipayGateway")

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
                OperationTrace.subEvent(log, "alipay-pay", null, "alipay payment started")
                val result =
                    runCatching { PayTask(target).payV2(orderInfo, true) }
                        .getOrElse { error ->
                            OperationTrace.subEvent(
                                log,
                                "alipay-pay",
                                "failure",
                                "alipay sdk failed: {}",
                                error.message,
                            )
                            return@withContext PenguinLifeWasherPaymentResult.Failed(
                                NETWORK_FAILURE_MESSAGE,
                            )
                        }
                val paymentResult = parseAlipayMapResult(result)
                when (paymentResult) {
                    PenguinLifeWasherPaymentResult.Success -> {
                        OperationTrace.subEvent(
                            log,
                            "alipay-pay",
                            "success",
                            "alipay payment succeeded",
                        )
                    }

                    PenguinLifeWasherPaymentResult.Cancelled -> {
                        OperationTrace.subEvent(
                            log,
                            "alipay-pay",
                            "unknown",
                            "alipay payment cancelled",
                        )
                    }

                    is PenguinLifeWasherPaymentResult.Failed -> {
                        OperationTrace.subEvent(
                            log,
                            "alipay-pay",
                            "failure",
                            "alipay payment failed: {}",
                            paymentResult.message,
                        )
                    }
                }
                paymentResult
            }
    }

/** 解析 `PayTask.payV2` 返回的 Map。 */
internal fun parseAlipayMapResult(result: Map<String, String>?): PenguinLifeWasherPaymentResult =
    parseAlipayStatus(
        status = result?.get(FIELD_RESULT_STATUS),
        memo = result?.get(FIELD_MEMO),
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

private const val FIELD_RESULT_STATUS = "resultStatus"
private const val FIELD_MEMO = "memo"
private const val STATUS_SUCCESS = "9000"
private const val STATUS_CANCELLED = "6001"
