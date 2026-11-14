package com.ryanliu.flash.penguinlife.remote

/**
 * 胖乖生活网关 Retrofit 接口：全表单 POST，响应为统一信封。
 *
 * body token 自动附加在远端数据源完成。
 */
interface PenguinLifeApiService {
    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_SEND_CODE)
    suspend fun sendCode(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_NEED_CAPTCHA)
    suspend fun needCaptcha(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_USER_REG)
    suspend fun userReg(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_USER_INFO)
    suspend fun userInfo(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_USER_BALANCE)
    suspend fun userBalance(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_USER_RELEASE)
    suspend fun userRelease(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_ORDER_LIST)
    suspend fun orderList(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_ORDER_DETAIL)
    suspend fun orderDetail(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope
}
