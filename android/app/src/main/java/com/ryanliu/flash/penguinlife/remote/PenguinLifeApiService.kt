package com.ryanliu.flash.penguinlife.remote

/**
 * 胖乖生活网关 Retrofit 接口：全表单 POST，响应为统一信封。
 *
 * body token 自动附加在远端数据源完成。
 */
@Suppress("TooManyFunctions")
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

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_GOODS_NORMAL_DETAILS)
    suspend fun goodsNormalDetails(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_GOODS_NORMAL_SKUS)
    suspend fun goodsNormalSkus(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_SHOP_OUTLINE_V2)
    suspend fun shopOutlineV2(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_CHECK_USER_IS_RISK)
    suspend fun checkUserIsRisk(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_IS_CHECK_LOCATION)
    suspend fun isCheckLocation(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_AFTER_PAY)
    suspend fun afterPay(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_ADD_USER_AFTER_PAY_CHANNEL)
    suspend fun addUserAfterPayChannel(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_GOODS_WATER_UNLOCK)
    suspend fun goodsWaterUnlock(
        @retrofit2.http.FieldMap fields: Map<String, String>,
        @retrofit2.http.Tag risk: PenguinLifeOrderRisk,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_MACHINE_MSG_SYNC)
    suspend fun machineMsgSync(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_GOODS_WATER_SYNC)
    suspend fun goodsWaterSync(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_GOODS_END_WATER)
    suspend fun goodsEndWater(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_ORDER_AFTER_PAY_CREATING)
    suspend fun orderAfterPayCreating(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope

    @retrofit2.http.FormUrlEncoded
    @retrofit2.http.POST(PenguinLifeApiConfig.PATH_ORDER_SYNC)
    suspend fun orderSync(
        @retrofit2.http.FieldMap fields: Map<String, String>,
    ): PenguinLifeApiEnvelope
}
