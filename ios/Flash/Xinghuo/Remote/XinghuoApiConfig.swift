import Foundation

/// 星火助手服务端常量。
enum XinghuoApiConfig {
    /// 服务端根地址，须以 `/` 结尾；该主机为 HTTP，明文访问需在 Info.plist 配置 ATS 例外。
    static let baseURL = "http://8.148.72.182:9527/"

    /// 登录：账密换取 Bearer token；站点根下的 `api/` 段为服务端接口前缀。
    static let pathLogin = "api/login"

    /// 常用设备清单（GET）。
    static let pathMachineList = "api/machine/list"

    /// 唤醒绑定设备，换取设备会话对象。
    static let pathMachineSelect = "api/machine/select"

    /// 绑定（或幂等更新）常用设备；已绑条目重复绑定服务端按更新处理。
    static let pathMachineBind = "api/machine/bind"

    static let headerAuthorization = "Authorization"
    static let headerContentType = "Content-Type"
    static let contentTypeJson = "application/json; charset=UTF-8"
    static let authBearerPrefix = "Bearer "

    /// 登录响应 `data` 中的会话 token 字段名。
    static let fieldToken = "token"
}