package com.ryanliu.flash.shower.data

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 浴室模块账号认证入口。
 *
 * 登录采用原生公共客户端的 Authorization Code + PKCE（RFC 8252、RFC 7636），
 * 授权请求通过系统浏览器完成；访问令牌绑定 `resource` 受众（RFC 8707）。
 */
interface ShowerAuthRepository {
    /** 当前已持久化的账号会话。 */
    val session: StateFlow<ShowerAuthSession>

    /** 认证流程产生的一次性用户消息（Toast 通道）。 */
    val messages: SharedFlow<String>

    /** 生成授权请求地址并记录本次流程的 state 与 PKCE verifier；由界面交给系统浏览器打开。 */
    fun beginAuthorization(): Result<String>

    /** 处理系统浏览器回跳地址；仅接受已登记的回跳 scheme 与路径。 */
    fun handleAuthorizationRedirect(uri: String)

    /** 清除本地会话并撤销远端刷新令牌；本地清除完成即返回。 */
    suspend fun logout()
}

/** 401 响应触发的令牌刷新入口；由 OkHttp Authenticator 同步调用。 */
fun interface ShowerTokenRefresher {
    /**
     * 使用失败请求携带的访问令牌换取新令牌；返回当前可用会话，刷新失败返回 null。
     *
     * 同一时刻只执行一次刷新；并发调用时若其他线程已完成刷新，直接返回新会话。
     */
    fun refreshSession(failedAccessToken: String): ShowerAuthSession?
}
