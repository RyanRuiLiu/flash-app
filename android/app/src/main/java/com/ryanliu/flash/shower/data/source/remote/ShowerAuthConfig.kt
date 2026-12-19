package com.ryanliu.flash.shower.data.source.remote

/**
 * Ryan Liu 账号中心 OAuth 2.0 公共客户端常量。
 *
 * 端点取自 `https://auth.ryanliu.cn/.well-known/openid-configuration`；
 * 客户端为原生公共客户端，不持有 client_secret，使用 Authorization Code + PKCE（S256）。
 */
internal object ShowerAuthConfig {
    const val ISSUER = "https://auth.ryanliu.cn/"

    /** 账号中心公共客户端 `app-flash-app` 的 client_id（显示名 `Flash`，无 client_secret）。 */
    const val CLIENT_ID = "8eff473bdb7b6de0d59f"

    /** 私有协议回跳地址（RFC 8252 7.1 反域名 scheme）。 */
    const val CALLBACK_SCHEME = "com.ryanliu.flash"
    const val CALLBACK_HOST = "oauth2redirect"
    const val REDIRECT_URI = "$CALLBACK_SCHEME://$CALLBACK_HOST"

    /** 授权范围仅表达 OIDC 客户端身份；业务权限由 ntu-shower 项目成员角色与 OPA 决定。 */
    const val SCOPE = "openid profile"

    /** RFC 8707 资源指示符：ntu-shower API 受众。 */
    const val RESOURCE = "https://ntu-shower.ryanliu.cn"

    const val PATH_AUTHORIZE = "login/oauth/authorize"
    const val PATH_TOKEN = "api/login/oauth/access_token"
    const val PATH_REFRESH = "api/login/oauth/refresh_token"
    const val PATH_REVOKE = "api/login/oauth/revoke"
    const val PATH_ME = "api/v1/auth/me"

    const val PARAM_RESPONSE_TYPE = "response_type"
    const val PARAM_CLIENT_ID = "client_id"
    const val PARAM_REDIRECT_URI = "redirect_uri"
    const val PARAM_SCOPE = "scope"
    const val PARAM_STATE = "state"
    const val PARAM_CODE_CHALLENGE = "code_challenge"
    const val PARAM_CODE_CHALLENGE_METHOD = "code_challenge_method"
    const val PARAM_RESOURCE = "resource"
    const val PARAM_CODE = "code"
    const val PARAM_CODE_VERIFIER = "code_verifier"
    const val PARAM_GRANT_TYPE = "grant_type"
    const val PARAM_REFRESH_TOKEN = "refresh_token"
    const val PARAM_ERROR = "error"
    const val PARAM_ERROR_DESCRIPTION = "error_description"
    const val PARAM_TOKEN = "token"
    const val PARAM_TOKEN_TYPE_HINT = "token_type_hint"

    const val RESPONSE_TYPE_CODE = "code"
    const val GRANT_TYPE_AUTHORIZATION_CODE = "authorization_code"
    const val GRANT_TYPE_REFRESH_TOKEN = "refresh_token"
    const val CODE_CHALLENGE_METHOD_S256 = "S256"
    const val TOKEN_TYPE_HINT_REFRESH_TOKEN = "refresh_token"
    const val TOKEN_TYPE_BEARER = "Bearer"
}
