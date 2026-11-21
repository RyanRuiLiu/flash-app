package com.ryanliu.flash.penguinlife.remote

/**
 * 胖乖生活官方 App 网关常量：头部名、版本串与全部接口路径。
 *
 * `Version` 与 UA 使用官方 App 1.143.1（build 291）的取值；签名串使用同一 VERSION。
 */
internal object PenguinLifeApiConfig {
    const val BASE_URL = "https://userapi.qiekj.com/"
    const val APP_SECRET = "nFU9pbG8YQoAe1kFh+E7eyrdlSLglwEJeA0wwHB1j5o="
    const val VERSION = "1.143.1"
    const val CHANNEL = "android_app"
    const val HOST = "userapi.qiekj.com"
    const val CONNECTION = "Keep-Alive"
    const val CONTENT_TYPE = "application/x-www-form-urlencoded;charset=UTF-8"
    const val USER_AGENT =
        "QEUser/1.143.1 (com.qiekj.user; build:291; Android 11; " +
            "userChannel:android_app; version:1.143.1) OkHttp/4.12.0"

    const val HEADER_VERSION = "Version"
    const val HEADER_CHANNEL = "channel"
    const val HEADER_TIMESTAMP = "timestamp"
    const val HEADER_SIGN = "sign"
    const val HEADER_USER_AGENT = "User-Agent"
    const val HEADER_CONTENT_TYPE = "Content-Type"
    const val HEADER_PHONE_BRAND = "phoneBrand"
    const val HEADER_HOST = "Host"
    const val HEADER_CONNECTION = "Connection"
    const val HEADER_AUTHORIZATION = "Authorization"
    const val HEADER_TOKEN = "token"
    const val HEADER_IMEI = "imei"
    const val HEADER_CATEGORY_CODE = "categoryCode"
    const val HEADER_LAT = "lat"
    const val HEADER_LNG = "lng"
    const val HEADER_ORDER_RISK_SIGN = "orderRiskSign"
    const val HEADER_ORDER_RISK_TIMESTAMP = "orderRiskTimestamp"

    const val PATH_SEND_CODE = "common/sms/sendCode"
    const val PATH_USER_REG = "user/reg"
    const val PATH_USER_INFO = "user/info"
    const val PATH_USER_BALANCE = "user/balance"
    const val PATH_USER_RELEASE = "user/release"
    const val PATH_ORDER_LIST = "order/list"
    const val PATH_ORDER_DETAIL = "order/detail"
    const val PATH_TRADE_DEVICE_FIND_FAULT = "trade/device/find_fault"
    const val PATH_COMBINE_DETAIL = "trade/combine/detail"
    const val PATH_GOODS_NORMAL_DETAILS = "goods/normal/details"
    const val PATH_GOODS_NORMAL_SKUS = "goods/normal/skus"
    const val PATH_GOODS_ATTACH_LIST_V3 = "goods/attachList/v3"
    const val PATH_TRADE_PREVIEW_V4 = "trade/preview/v4"
    const val PATH_TRADE_CREATE = "trade/create"
    const val PATH_PAY_CHANNEL_PREPAY = "payChannelRoute/prePay"
    const val PATH_PAY_CHANNEL_AGAIN_PAY = "payChannelRoute/againPay"
    const val PATH_TRADE_CHECK_DEVICE_STATUS = "trade/check_device_status"
    const val PATH_MACHINE_SYNC = "machine/sync"
    const val PATH_PAY_UNIFY_PREPAY = "pay/unify/prePay"
    const val PATH_PAY_UNIFY_PAY = "pay/unify/pay"
    const val PATH_ORDER_PAY_STATUS = "order/pay_status"
    const val PATH_MACHINE_DEVICE_IS_START = "machine/device_is_start"
    const val PATH_GOODS_WATER_SYNC = "goods/water/sync"
    const val PATH_GOODS_WATER_UNLOCK = "goods/water/unlock"
    const val PATH_GOODS_END_WATER = "goods/endWater"
    const val PATH_GOODS_SCAN_V2 = "goods/scan/v2"
    const val PATH_ORDER_AFTER_PAY_CREATING = "order/afterPay/creating"
    const val PATH_ORDER_SYNC = "order/sync"
    const val PATH_MACHINE_MSG_SYNC = "machine/msg/sync"
    const val PATH_SHOP_OUTLINE_V2 = "shop/outline/v2"
    const val PATH_AFTER_PAY = "payChannelRoute/afterPay"
    const val PATH_ADD_USER_AFTER_PAY_CHANNEL = "payChannelRoute/addUserAfterPayChannel"
    const val PATH_CHECK_USER_IS_RISK = "userIntegral/checkUserIsRisk"
    const val PATH_IS_CHECK_LOCATION = "orderRisk/isCheckLocation"

    /** 仅用于 `user/release` body 的 channel 值；与请求 Header `channel` 分离。 */
    const val CHANNEL_RELEASE = "wechat"

    const val FIELD_PHONE = "phone"
    const val FIELD_TEMPLATE = "template"
    const val FIELD_VERIFY = "verify"
    const val FIELD_CHANNEL = "channel"
    const val FIELD_PAGE = "page"
    const val FIELD_PAGE_SIZE = "pageSize"
    const val FIELD_ORDER_ID = "orderId"
    const val FIELD_ORDER_NO = "orderNo"
    const val FIELD_ORDER_STATUS = "orderStatus"
    const val FIELD_DISPLAY_TAG = "displayTag"
    const val FIELD_TOKEN = "token"
    const val FIELD_SHOP_ID = "shopId"
    const val FIELD_GOODS_CATEGORY = "goodsCategory"
    const val FIELD_GOODS_ID = "goodsId"
    const val FIELD_SKU_ID = "skuId"
    const val FIELD_ORG_ID = "orgId"
    const val FIELD_IMEI_LOWER = "imei"
    const val FIELD_USE_TICKET = "useTicket"
    const val FIELD_METHOD = "method"
    const val FIELD_CATEGORY_CODE = "categoryCode"
    const val FIELD_PROMOTIONS = "promotions"
    const val FIELD_MSG_ID = "msgId"
    const val FIELD_PAY_TYPE = "payType"
    const val FIELD_COMBINE_NO = "combineNo"
    const val FIELD_COMBINE_ORDER_STATUS = "combineOrderStatus"
    const val FIELD_CONFIRM_SELECTED_STATUS = "confirmSelectedStatus"
    const val FIELD_AGAIN_FLAG = "againFlag"
    const val FIELD_HIT_AD = "hitAd"
    const val FIELD_PAY_PRICE = "payPrice"
    const val FIELD_FORBIDDEN_PROMOTIONS = "forbiddenPromotions"
    const val FIELD_IS_AUTO_SELECT_PROMOTION = "isAutoSelectPromotion"
    const val FIELD_ITEMS = "items"

    const val TEMPLATE_REG = "reg"

    /** 订单类型「饮水」的 displayTag 请求值。 */
    const val DISPLAY_TAG_WATER = "003"

    /** 订单状态「全部」的请求值（空串）。 */
    const val ORDER_STATUS_ALL = ""

    /** 饮水机设备类型编码；开阀 orderRiskSign 的默认 categoryCode。 */
    const val CATEGORY_CODE_WATER_DISPENSER = "04"

    /** 洗衣机设备类型编码。 */
    const val CATEGORY_CODE_WASHER = "00"
}
