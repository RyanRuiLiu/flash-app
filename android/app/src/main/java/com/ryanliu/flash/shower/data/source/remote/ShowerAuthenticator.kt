package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.shower.data.ShowerTokenRefresher
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

private const val HTTP_UNAUTHORIZED = 401

/**
 * 浴室 HTTP 401 处理：使用刷新令牌换取新访问令牌后重试原请求一次。
 *
 * 匿名请求（未带 Authorization 头）的 401 原样返回；已经重试过的请求不再刷新，
 * 避免服务端持续拒绝时形成循环。
 */
internal class ShowerAuthenticator(
    private val tokenRefresher: ShowerTokenRefresher,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        val authorization =
            response.request.header(ShowerApiConfig.HEADER_AUTHORIZATION)
        val failedToken =
            authorization
                ?.removePrefix(ShowerApiConfig.AUTH_BEARER_PREFIX)
                ?.trim()
                .orEmpty()
        val refreshed =
            when {
                response.code != HTTP_UNAUTHORIZED -> null
                response.priorResponse != null -> null
                authorization == null || failedToken.isBlank() -> null
                else -> tokenRefresher.refreshSession(failedToken)
            } ?: return null
        return response.request
            .newBuilder()
            .header(
                ShowerApiConfig.HEADER_AUTHORIZATION,
                ShowerApiConfig.AUTH_BEARER_PREFIX + refreshed.accessToken,
            ).build()
    }
}
