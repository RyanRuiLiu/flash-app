package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerCredentialsHolder
import okhttp3.Interceptor
import okhttp3.Response

/** 从 Holder 读取身份标识并写入 `X-Identity`；空标识匿名发出。 */
internal class ShowerAuthInterceptor(
    private val credentialsHolder: ShowerCredentialsHolder,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        // OkHttp 工作线程等待磁盘水合：主线程不再为凭据装载阻塞；超时按当前内存凭据继续。
        credentialsHolder.awaitHydration(HYDRATION_WAIT_TIMEOUT_MS)
        val identity = credentialsHolder.credentials.token.trim()
        val signed =
            if (identity.isBlank()) {
                original
            } else {
                original
                    .newBuilder()
                    .header(ShowerApiConfig.HEADER_IDENTITY, identity)
                    .build()
            }
        return chain.proceed(signed)
    }

    private companion object {
        const val HYDRATION_WAIT_TIMEOUT_MS = 3_000L
    }
}
