package com.ryanliu.flash.xinghuo.remote

/** 星火助手服务端常量。 */
internal object XinghuoApiConfig {
    /** 服务端根地址，须以 `/` 结尾；该主机为 HTTP，明文豁免见 network_security_config。 */
    const val BASE_URL = "http://8.148.72.182:9527/"

    /** 登录：账密换取 Bearer token；站点根下的 `api/` 段为服务端接口前缀。 */
    const val PATH_LOGIN = "api/login"

    /** 常用设备清单（GET）。 */
    const val PATH_MACHINE_LIST = "api/machine/list"

    /** 唤醒绑定设备，换取设备会话对象。 */
    const val PATH_MACHINE_SELECT = "api/machine/select"

    /** 按会话与所选服务测算最优卡券，换发会话 token。 */
    const val PATH_ORDER_PREVIEW = "api/order/preview"

    /** 绑定常用设备（无码形态：code_value 填 machine_id，星火前端同款兜底）。 */
    const val PATH_MACHINE_BIND = "api/machine/bind"

    const val HEADER_AUTHORIZATION = "Authorization"
    const val AUTH_BEARER_PREFIX = "Bearer "

    /** 登录响应 `data` 中的会话 token 字段名。 */
    const val FIELD_TOKEN = "token"
}
