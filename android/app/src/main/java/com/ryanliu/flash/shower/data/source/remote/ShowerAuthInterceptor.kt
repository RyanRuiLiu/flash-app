package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import okhttp3.Interceptor
import okhttp3.Response
import timber.log.Timber

/** 请求 tag：标记该请求使用延长服务密钥鉴权（hold 端点凭据与常规接口凭据分离）。 */
internal object ShowerHoldAuthTag

/** 从 Holder 读取凭据并以 `Authorization: Bearer` 发出；空凭据匿名发出（读类接口公开）。 */
internal class ShowerAuthInterceptor(
    private val credentialsHolder: ShowerCredentialsHolder,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        // OkHttp 工作线程等待磁盘水合：主线程不再为凭据装载阻塞；超时按当前内存凭据继续。
        val hydrated = credentialsHolder.awaitHydration(HYDRATION_WAIT_TIMEOUT_MS)
        if (!hydrated) {
            Timber.w("浴室凭据水合等待超时，本次请求按当前内存凭据发出")
        }
        // hold 端点要求 ntushower_ API 密钥，与常规接口凭据（服务端会话 JWT）分离。
        val credentials = credentialsHolder.credentials
        val apiKey =
            (
                if (original.tag(ShowerHoldAuthTag::class.java) != null) {
                    credentials.holdApiKey
                } else {
                    credentials.apikey
                }
            ).trim()
        val signed =
            if (apiKey.isBlank()) {
                original
            } else {
                original
                    .newBuilder()
                    .header(
                        ShowerApiConfig.HEADER_AUTHORIZATION,
                        ShowerApiConfig.AUTH_BEARER_PREFIX + apiKey,
                    ).build()
            }
        return chain.proceed(signed)
    }

    private companion object {
        const val HYDRATION_WAIT_TIMEOUT_MS = 3_000L
    }
}
