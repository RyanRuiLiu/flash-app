package com.ryanliu.flash.xinghuo.remote

import kotlinx.serialization.Serializable

/** 星火助手登录请求体。 */
@Serializable
data class XinghuoLoginRequest(
    val account: String,
    val password: String,
)

/** 星火助手 Retrofit 接口；Bearer 鉴权头由 OkHttp 拦截器统一注入。 */
interface XinghuoApiService {
    @retrofit2.http.POST(XinghuoApiConfig.PATH_LOGIN)
    suspend fun login(
        @retrofit2.http.Body request: XinghuoLoginRequest,
    ): XinghuoEnvelope

    @retrofit2.http.GET(XinghuoApiConfig.PATH_MACHINE_LIST)
    suspend fun machineList(): XinghuoEnvelope

    @retrofit2.http.POST(XinghuoApiConfig.PATH_MACHINE_SELECT)
    suspend fun machineSelect(
        @retrofit2.http.Body request: XinghuoMachineSelectRequest,
    ): XinghuoEnvelope

    @retrofit2.http.POST(XinghuoApiConfig.PATH_ORDER_PREVIEW)
    suspend fun orderPreview(
        @retrofit2.http.Body request: XinghuoOrderPreviewRequest,
    ): XinghuoEnvelope

    @retrofit2.http.POST(XinghuoApiConfig.PATH_MACHINE_BIND)
    suspend fun machineBind(
        @retrofit2.http.Body request: XinghuoMachineBindRequest,
    ): XinghuoEnvelope
}
