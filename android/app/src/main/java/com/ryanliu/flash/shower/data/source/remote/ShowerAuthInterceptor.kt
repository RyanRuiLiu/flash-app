package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.ShowerAuthSessionHolder
import okhttp3.Interceptor
import okhttp3.Response
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerAuthInterceptor")

/** 从会话 Holder 读取访问令牌并以 `Authorization: Bearer` 发出；未登录时匿名发出（读类接口公开）。 */
internal class ShowerAuthInterceptor(
    private val sessionHolder: ShowerAuthSessionHolder,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        // OkHttp 工作线程等待磁盘水合：主线程不再为会话装载阻塞；超时按当前内存会话继续。
        val hydrated = sessionHolder.awaitHydration(HYDRATION_WAIT_TIMEOUT_MS)
        if (!hydrated) {
            OperationTrace.event(
                logger = log,
                action = "http-auth",
                category = "network",
                outcome = "failure",
                message =
                    "shower auth session hydration timeout, " +
                        "request sent with in-memory session",
            )
        }
        val accessToken = sessionHolder.session.accessToken.trim()
        val signed =
            if (accessToken.isBlank()) {
                original
            } else {
                original
                    .newBuilder()
                    .header(
                        ShowerApiConfig.HEADER_AUTHORIZATION,
                        ShowerApiConfig.AUTH_BEARER_PREFIX + accessToken,
                    ).build()
            }
        return chain.proceed(signed)
    }

    private companion object {
        const val HYDRATION_WAIT_TIMEOUT_MS = 3_000L
    }
}
