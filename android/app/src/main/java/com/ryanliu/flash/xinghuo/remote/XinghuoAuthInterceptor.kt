package com.ryanliu.flash.xinghuo.remote

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.xinghuo.core.XinghuoSessionHolder
import okhttp3.Interceptor
import okhttp3.Response
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("XinghuoAuthInterceptor")

/** 从 Holder 读取 token 并以 `Authorization: Bearer` 发出；无 token 匿名发出。 */
internal class XinghuoAuthInterceptor(
    private val sessionHolder: XinghuoSessionHolder,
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
                message = "xinghuo session hydration timeout, request sent with in-memory session",
            )
        }
        val token = sessionHolder.session.token.trim()
        val signed =
            if (token.isBlank()) {
                original
            } else {
                original
                    .newBuilder()
                    .header(
                        XinghuoApiConfig.HEADER_AUTHORIZATION,
                        XinghuoApiConfig.AUTH_BEARER_PREFIX + token,
                    ).build()
            }
        return chain.proceed(signed)
    }

    private companion object {
        const val HYDRATION_WAIT_TIMEOUT_MS = 3_000L
    }
}
