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
}
