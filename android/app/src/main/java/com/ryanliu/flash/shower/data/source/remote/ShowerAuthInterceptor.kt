package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import okhttp3.Interceptor
import okhttp3.Response
import timber.log.Timber

/** 从 Holder 读取 apikey 并以 `Authorization: Bearer` 发出；空 apikey 匿名发出（读类接口公开）。 */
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
        val apikey = credentialsHolder.credentials.apikey.trim()
        val signed =
            if (apikey.isBlank()) {
                original
            } else {
                original
                    .newBuilder()
                    .header(
                        ShowerApiConfig.HEADER_AUTHORIZATION,
                        ShowerApiConfig.AUTH_BEARER_PREFIX + apikey,
                    ).build()
            }
        return chain.proceed(signed)
    }

    private companion object {
        const val HYDRATION_WAIT_TIMEOUT_MS = 3_000L
    }
}
