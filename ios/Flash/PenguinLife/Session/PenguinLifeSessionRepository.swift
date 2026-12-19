import Foundation

/// 会话业务规则：登录（短信验证码）、登出、token 导入。
final class PenguinLifeSessionRepository {
    private let logger = FlashLogger(name: "PenguinLifeSessionRepository")
    private let remote: PenguinLifeRemoteDataSource
    private let sessionHolder: PenguinLifeSessionHolder
    private let localStore: PenguinLifeLocalSessionStore

    init(
        remote: PenguinLifeRemoteDataSource,
        sessionHolder: PenguinLifeSessionHolder,
        localStore: PenguinLifeLocalSessionStore
    ) {
        self.remote = remote
        self.sessionHolder = sessionHolder
        self.localStore = localStore
    }

    /// 发送登录验证码。
    func sendLoginCode(phone: String) async throws {
        let result = await remote.sendCode(fields: [
            PenguinLifeApiConfig.fieldPhone: phone,
            PenguinLifeApiConfig.fieldTemplate: PenguinLifeApiConfig.templateReg,
        ])
        let envelope = try result.get()
        try envelope.requireSuccess()
    }

    /// 短信验证码登录；成功后持久化会话。
    func login(phone: String, verify: String) async throws {
        let result = await remote.userReg(fields: [
            PenguinLifeApiConfig.fieldChannel: PenguinLifeApiConfig.channel,
            PenguinLifeApiConfig.fieldPhone: phone,
            PenguinLifeApiConfig.fieldVerify: verify,
        ])
        let envelope = try result.get()
        try envelope.requireSuccess()
        let token = decodeScalar(envelope, field: "token")
        if token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            // code=0 但服务端未发放 token（如 forcedBind 场景）。
            throw PenguinLifeError.business(code: envelope.code, message: "登录失败，服务端未返回 Token")
        }
        try persistSession(token: token, phone: phone)
    }

    /// 仅清除本地登录信息；服务端 token 不注销，仍可经 Token 导入复用。
    func clearLocalSession() throws {
        try localStore.clearSession()
    }

    /// 退出登录：有 token 时先请求服务端注销，随后清本地会话。
    func logout() async throws {
        let token = sessionHolder.session.token
        if token.isEmpty {
            clearSessionQuietly()
            return
        }
        let releaseResult = await remote.userRelease(fields: [
            PenguinLifeApiConfig.fieldChannel: PenguinLifeApiConfig.channelRelease,
        ])
        clearSessionQuietly()
        let envelope = try releaseResult.get()
        try envelope.requireSuccess()
    }

    /// 导入既有 token：经 user/info 校验后保存；校验响应携带的手机号一并入库。
    func importSession(token: String) async throws {
        let result = await remote.userInfo(fields: [PenguinLifeApiConfig.fieldToken: token])
        let envelope = try result.get()
        try envelope.requireSuccess()
        let phone = decodeScalar(envelope, field: "phone")
        try persistSession(token: token, phone: phone)
    }

    /// 持久化登录会话；取消异常向上传播，落盘与加解密失败按登录失败处理。
    private func persistSession(token: String, phone: String) throws {
        try localStore.saveSession(PenguinLifeSession(token: token, phone: phone))
    }

    /// 清本地会话；落盘失败不阻塞登出，内存会话仍清空（不再以旧 token 发请求）。
    private func clearSessionQuietly() {
        do {
            try localStore.clearSession()
        } catch {
            OperationTrace.failure(logger, error, "退出登录清理本地会话落盘失败，仅清内存会话")
            sessionHolder.set(PenguinLifeSession())
        }
    }

    private func decodeScalar(_ envelope: PenguinLifeApiEnvelope, field: String) -> String {
        guard case .object(let payload) = envelope.data else {
            return ""
        }
        switch payload[field] {
        case .string(let value):
            return value
        case .number(let value):
            return NSDecimalNumber(decimal: value).stringValue
        case .bool(let value):
            return value ? "true" : "false"
        default:
            return ""
        }
    }
}