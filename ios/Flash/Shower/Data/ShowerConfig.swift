import Foundation

/// 浴室业务接口配置。
enum ShowerApiConfig {
    /// 服务端根地址，须以 `/` 结尾。
    static let httpsBase = "https://ntu-shower.ryanliu.cn/"
    static let httpsBaseURL = URL(string: httpsBase)!
    static let deviceId = "1c94310a536777d6"
    static let wssURL = URL(string: "wss://ntu-shower.ryanliu.cn/api/v1/stream?device_id=\(deviceId)")!

    static let pathAssign = "api/v1/devices/\(deviceId)/assign"
    static let pathSettle = "api/v1/devices/\(deviceId)/settle"
    static let pathRelease = "api/v1/devices/\(deviceId)/release"
    static let pathWaterOpen = "api/v1/devices/\(deviceId)/water/open"
    static let pathWaterClose = "api/v1/devices/\(deviceId)/water/close"
    static let pathWaterStatus = "api/v1/devices/\(deviceId)/water"
    static let pathHold = "api/v1/devices/\(deviceId)/hold"
    static let pathHoldResume = "api/v1/devices/\(deviceId)/resume"
    static let pathDevices = "api/v1/devices"
    static let pathDoors = "api/v1/doors?device_id=\(deviceId)"

    static let commandTimeoutSeconds: TimeInterval = 30
    static let bootstrapTimeoutSeconds: TimeInterval = 10
    static let bootstrapTimeoutMs = 10_000
    static let wssPingIntervalSeconds: TimeInterval = 30
    static let reconnectBackoffInitialMs = 1_000
    static let reconnectBackoffMaxMs = 30_000

    static let headerAuthorization = "Authorization"
    static let headerContentType = "Content-Type"
    static let headerAccept = "Accept"
    static let authBearerPrefix = "Bearer "
    static let contentTypeJson = "application/json; charset=utf-8"
    static let contentTypeForm = "application/x-www-form-urlencoded"
    static let acceptJson = "application/json"

    static let fieldDoorNo = "door_no"
    static let fieldCertNo = "cert_no"
    static let fieldPassword = "password"
    static let statusOk = "ok"

    static let networkFailureMessage = "网络异常，请稍后重试"
}

/// Ryan Liu 账号中心 OAuth 2.0 公共客户端常量（PKCE S256）。
enum ShowerAuthConfig {
    static let issuerID = "https://auth.ryanliu.cn"
    static let issuer = "https://auth.ryanliu.cn/"
    static let issuerURL = URL(string: issuer)!

    static let clientId = "8eff473bdb7b6de0d59f"
    static let callbackScheme = "com.ryanliu.flash"
    static let callbackPath = "/oauth2redirect"
    static let redirectURI = "\(callbackScheme):\(callbackPath)"
    static let scope = "openid profile"
    static let resource = "https://ntu-shower.ryanliu.cn"

    static let pathAuthorize = "login/oauth/authorize"
    static let pathToken = "api/login/oauth/access_token"
    static let pathRevoke = "api/login/oauth/revoke"
    static let pathMe = "api/v1/auth/me"

    static let responseTypeCode = "code"
    static let grantTypeAuthorizationCode = "authorization_code"
    static let grantTypeRefreshToken = "refresh_token"
    static let codeChallengeMethodS256 = "S256"
    static let tokenTypeHintRefreshToken = "refresh_token"
    static let tokenTypeBearer = "Bearer"

    static let paramResponseType = "response_type"
    static let paramClientId = "client_id"
    static let paramRedirectUri = "redirect_uri"
    static let paramScope = "scope"
    static let paramState = "state"
    static let paramIssuer = "iss"
    static let paramCodeChallenge = "code_challenge"
    static let paramCodeChallengeMethod = "code_challenge_method"
    static let paramResource = "resource"
    static let paramCode = "code"
    static let paramCodeVerifier = "code_verifier"
    static let paramGrantType = "grant_type"
    static let paramRefreshToken = "refresh_token"
    static let paramError = "error"
    static let paramErrorDescription = "error_description"
    static let paramToken = "token"
    static let paramTokenTypeHint = "token_type_hint"

    /// 校验回调地址：仅接受与登记地址完全一致的回调（查询参数由授权响应携带）。
    static func matchesRedirectUri(_ url: URL) -> Bool {
        url.scheme?.lowercased() == callbackScheme &&
            url.host == nil &&
            url.path == callbackPath &&
            url.fragment == nil
    }
}