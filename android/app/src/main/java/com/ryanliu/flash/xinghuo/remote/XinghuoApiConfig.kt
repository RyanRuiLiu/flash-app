package com.ryanliu.flash.xinghuo.remote

/** 星火助手服务端常量。 */
internal object XinghuoApiConfig {
    /** 服务端根地址，须以 `/` 结尾；该主机为 HTTP，明文豁免见 network_security_config。 */
    const val BASE_URL = "http://8.148.72.182:9527/"

    /** 登录：账密换取 Bearer token；站点根下的 `api/` 段为服务端接口前缀。 */
    const val PATH_LOGIN = "api/login"

    const val HEADER_AUTHORIZATION = "Authorization"
    const val AUTH_BEARER_PREFIX = "Bearer "

    /** 登录响应 `data` 中的会话 token 字段名。 */
    const val FIELD_TOKEN = "token"
}
