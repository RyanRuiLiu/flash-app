package com.ryanliu.flash.penguinlife.remote

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.core.PenguinLifeSessionHolder
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeInterceptor")

/**
 * 开阀/下单风控上下文：经 OkHttp 请求 tag 传入，触发风控六头附加。
 */
data class PenguinLifeOrderRisk(
    val imei: String,
    val lat: String,
    val lng: String,
    val categoryCode: String = PenguinLifeApiConfig.CATEGORY_CODE_WATER_DISPENSER,
)

/**
 * 为每个请求附加官方 App 鉴权头并计算 sign；不修改请求 body。
 *
 * 请求 tag 携带 [PenguinLifeTokenOverride] 时（洗衣机截取模式支付链）以覆盖 token
 * 计算 sign 与 Authorization；否则使用会话 Holder（无 token 时不设置 Authorization），
 * Authorization 与 sign/orderRiskSign 明文 token 保持一致。
 */
internal class PenguinLifeAuthInterceptor(
    private val sessionHolder: PenguinLifeSessionHolder,
    private val signCalculator: PenguinLifeSignCalculator,
    private val phoneBrand: () -> String,
    private val clock: () -> Long = System::currentTimeMillis,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val override = original.tag(PenguinLifeTokenOverride::class.java)
        if (override != null) {
            return proceed(chain, original, override.token)
        }
        // OkHttp 工作线程等待磁盘水合：主线程不再为会话装载阻塞；超时按当前内存会话继续。
        val hydrated = sessionHolder.awaitHydration(HYDRATION_WAIT_TIMEOUT_MS)
        if (!hydrated) {
            OperationTrace.event(
                logger = log,
                action = "http-auth",
                category = "network",
                outcome = "failure",
                message = "session hydration timeout, request sent with in-memory session",
            )
        }
        return proceed(chain, original, sessionHolder.session.token)
    }

    private fun proceed(
        chain: Interceptor.Chain,
        original: Request,
        token: String,
    ): Response {
        val timestamp = clock().toString()
        val sign =
            signCalculator.sign(
                encodedPath = original.url.encodedPath,
                token = token,
                timestamp = timestamp,
            )
        val signed =
            original
                .newBuilder()
                .header(PenguinLifeApiConfig.HEADER_VERSION, PenguinLifeApiConfig.VERSION)
                .header(PenguinLifeApiConfig.HEADER_CHANNEL, PenguinLifeApiConfig.CHANNEL)
                .header(PenguinLifeApiConfig.HEADER_TIMESTAMP, timestamp)
                .header(PenguinLifeApiConfig.HEADER_SIGN, sign)
                .header(PenguinLifeApiConfig.HEADER_USER_AGENT, PenguinLifeApiConfig.USER_AGENT)
                .header(PenguinLifeApiConfig.HEADER_CONTENT_TYPE, PenguinLifeApiConfig.CONTENT_TYPE)
                .header(PenguinLifeApiConfig.HEADER_PHONE_BRAND, phoneBrand())
                .header(PenguinLifeApiConfig.HEADER_HOST, PenguinLifeApiConfig.HOST)
                .header(PenguinLifeApiConfig.HEADER_CONNECTION, PenguinLifeApiConfig.CONNECTION)
                .apply {
                    if (token.isNotBlank()) {
                        header(PenguinLifeApiConfig.HEADER_AUTHORIZATION, token)
                    }
                    val orderRisk = original.tag(PenguinLifeOrderRisk::class.java)
                    if (orderRisk != null) {
                        val orderRiskSign =
                            signCalculator.orderRiskSign(
                                token = token,
                                timestamp = timestamp,
                                imei = orderRisk.imei,
                                lat = orderRisk.lat,
                                lng = orderRisk.lng,
                                categoryCode = orderRisk.categoryCode,
                                encodedPath = original.url.encodedPath,
                            )
                        header(PenguinLifeApiConfig.HEADER_IMEI, orderRisk.imei)
                        header(PenguinLifeApiConfig.HEADER_CATEGORY_CODE, orderRisk.categoryCode)
                        header(PenguinLifeApiConfig.HEADER_LAT, orderRisk.lat)
                        header(PenguinLifeApiConfig.HEADER_LNG, orderRisk.lng)
                        header(PenguinLifeApiConfig.HEADER_ORDER_RISK_SIGN, orderRiskSign)
                        header(PenguinLifeApiConfig.HEADER_ORDER_RISK_TIMESTAMP, timestamp)
                    }
                }.build()
        return chain.proceed(signed)
    }

    private companion object {
        const val HYDRATION_WAIT_TIMEOUT_MS = 3_000L
    }
}
