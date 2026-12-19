import Foundation

/// 令牌端点返回的 OAuth 错误响应（RFC 6749 §5.2）；`code` 为协议定义的 error 字段。
struct ShowerOAuthFailure: Error, LocalizedError, Equatable {
    let code: String
    let message: String

    var errorDescription: String? {
        message
    }
}

/// 令牌端点返回的访问/刷新令牌对。
struct ShowerAuthToken: Equatable {
    let accessToken: String
    let refreshToken: String
}

/// ntu-shower `/api/v1/auth/me` 返回的账号标识与展示信息。
struct ShowerMe: Equatable {
    let subject: String
    let username: String
    let name: String
}

/// Ryan Liu 账号中心与 ntu-shower 身份接口的远端数据源。
///
/// 令牌交换与刷新按 RFC 6749 §4.1.3/§6 使用 `application/x-www-form-urlencoded` 提交到
/// `token_endpoint`；撤销按 RFC 7009 §2.1 以表单请求体提交。
final class ShowerAuthRemoteDataSource {
    private let logger = FlashLogger(name: "ShowerAuthRemoteDataSource")
    private let authBaseURL: URL
    private let apiBaseURL: URL
    private let httpClient: ShowerHTTPClient
    private let decoder = JSONDecoder()

    init(
        authBaseURL: URL = ShowerAuthConfig.issuerURL,
        apiBaseURL: URL = ShowerApiConfig.httpsBaseURL,
        urlSession: URLSession? = nil,
        requestTimeoutSeconds: TimeInterval = TimeInterval(ShowerApiConfig.commandTimeoutSeconds)
    ) {
        self.authBaseURL = authBaseURL
        self.apiBaseURL = apiBaseURL
        self.httpClient = ShowerHTTPClient(
            urlSession: urlSession,
            requestTimeoutSeconds: requestTimeoutSeconds
        )
    }

    /// Authorization Code + PKCE 兑换令牌。
    func exchangeAuthorizationCode(code: String, codeVerifier: String) async throws -> ShowerAuthToken {
        let raw = try await sendTokenRequest(
            path: ShowerAuthConfig.pathToken,
            fields: [
                ShowerAuthConfig.paramGrantType: ShowerAuthConfig.grantTypeAuthorizationCode,
                ShowerAuthConfig.paramCode: code,
                ShowerAuthConfig.paramCodeVerifier: codeVerifier,
                ShowerAuthConfig.paramRedirectUri: ShowerAuthConfig.redirectURI,
                ShowerAuthConfig.paramClientId: ShowerAuthConfig.clientId,
                ShowerAuthConfig.paramResource: ShowerAuthConfig.resource,
            ]
        )
        return try parseToken(raw)
    }

    /// 使用刷新令牌换取轮换后的新令牌对。
    func refreshToken(_ refreshToken: String) async throws -> ShowerAuthToken {
        let raw = try await sendTokenRequest(
            path: ShowerAuthConfig.pathToken,
            fields: [
                ShowerAuthConfig.paramGrantType: ShowerAuthConfig.grantTypeRefreshToken,
                ShowerAuthConfig.paramRefreshToken: refreshToken,
                ShowerAuthConfig.paramClientId: ShowerAuthConfig.clientId,
                ShowerAuthConfig.paramResource: ShowerAuthConfig.resource,
            ],
            classifyOAuthError: true
        )
        return try parseToken(raw)
    }

    /// 读取当前令牌对应的项目身份与展示名称。
    func fetchMe(accessToken: String) async throws -> ShowerMe {
        let path = ShowerAuthConfig.pathMe
        let url = try resolve(apiBaseURL, path: path, failureMessage: "无法解析账号信息地址: \(path)")
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.setValue(
            ShowerApiConfig.authBearerPrefix + accessToken,
            forHTTPHeaderField: ShowerApiConfig.headerAuthorization
        )
        let (data, response) = try await httpClient.send(request)
        let raw = String(decoding: data, as: UTF8.self)
        if !(200...299).contains(response.statusCode) {
            throw ShowerBusinessError(
                showerProblemDetail(raw, logger: logger) ?? ShowerApiConfig.networkFailureMessage
            )
        }
        let dto = try decoder.decode(MeResponseDTO.self, from: data)
        if dto.subject.trimmedNonBlank == nil {
            throw ShowerBusinessError("账号信息缺少 subject")
        }
        if dto.username.trimmedNonBlank == nil {
            throw ShowerBusinessError("账号信息缺少 username")
        }
        let name = dto.name.trimmedNonBlank != nil ? dto.name : dto.username
        return ShowerMe(subject: dto.subject, username: dto.username, name: name)
    }

    /// 撤销刷新令牌（RFC 7009）；本地登出不依赖该请求成功。
    func revokeRefreshToken(_ refreshToken: String) async throws {
        let path = ShowerAuthConfig.pathRevoke
        let url = try resolve(authBaseURL, path: path, failureMessage: "无法解析令牌撤销地址: \(path)")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue(ShowerApiConfig.contentTypeForm, forHTTPHeaderField: ShowerApiConfig.headerContentType)
        request.setValue(ShowerApiConfig.acceptJson, forHTTPHeaderField: ShowerApiConfig.headerAccept)
        request.httpBody = PenguinLifeApiClient.formEncode([
            ShowerAuthConfig.paramToken: refreshToken,
            ShowerAuthConfig.paramTokenTypeHint: ShowerAuthConfig.tokenTypeHintRefreshToken,
            ShowerAuthConfig.paramClientId: ShowerAuthConfig.clientId,
        ])
        let (data, response) = try await httpClient.send(request)
        if !(200...299).contains(response.statusCode) {
            let raw = String(decoding: data, as: UTF8.self)
            throw ShowerBusinessError(oauthError(raw) ?? ShowerApiConfig.networkFailureMessage)
        }
    }

    private func sendTokenRequest(
        path: String,
        fields: [String: String],
        classifyOAuthError: Bool = false
    ) async throws -> String {
        let url = try resolve(authBaseURL, path: path, failureMessage: "无法解析令牌端点地址: \(path)")
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue(ShowerApiConfig.contentTypeForm, forHTTPHeaderField: ShowerApiConfig.headerContentType)
        request.setValue(ShowerApiConfig.acceptJson, forHTTPHeaderField: ShowerApiConfig.headerAccept)
        request.httpBody = PenguinLifeApiClient.formEncode(fields)
        let (data, response) = try await httpClient.send(request)
        let raw = String(decoding: data, as: UTF8.self)
        if !(200...299).contains(response.statusCode) {
            if classifyOAuthError, let failure = oauthFailure(raw) {
                throw failure
            }
            throw ShowerBusinessError(oauthError(raw) ?? ShowerApiConfig.networkFailureMessage)
        }
        return raw
    }

    private func parseToken(_ raw: String) throws -> ShowerAuthToken {
        let dto = try decoder.decode(TokenResponseDTO.self, from: Data(raw.utf8))
        guard dto.accessToken.trimmedNonBlank != nil else {
            throw ShowerBusinessError("令牌响应缺少 access_token")
        }
        guard dto.refreshToken.trimmedNonBlank != nil else {
            throw ShowerBusinessError("令牌响应缺少 refresh_token")
        }
        guard dto.tokenType.caseInsensitiveCompare(ShowerAuthConfig.tokenTypeBearer) == .orderedSame else {
            throw ShowerBusinessError("令牌响应 token_type 非 Bearer: \(dto.tokenType)")
        }
        return ShowerAuthToken(accessToken: dto.accessToken, refreshToken: dto.refreshToken)
    }

    private func oauthFailure(_ raw: String) -> ShowerOAuthFailure? {
        guard let data = raw.data(using: .utf8),
              let object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let code = ShowerJsonSupport.string(object[ShowerAuthConfig.paramError]),
              code.trimmedNonBlank != nil else {
            return nil
        }
        let description = ShowerJsonSupport.string(object[ShowerAuthConfig.paramErrorDescription])
        let message = description?.trimmedNonBlank != nil ? description! : code
        return ShowerOAuthFailure(code: code, message: message)
    }

    private func oauthError(_ raw: String) -> String? {
        guard let data = raw.data(using: .utf8),
              let object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            return nil
        }
        for key in [ShowerAuthConfig.paramErrorDescription, ShowerAuthConfig.paramError] {
            if let text = ShowerJsonSupport.string(object[key]), text.trimmedNonBlank != nil {
                return text
            }
        }
        return nil
    }

    private func resolve(_ base: URL, path: String, failureMessage: String) throws -> URL {
        guard let url = URL(string: path, relativeTo: base)?.absoluteURL else {
            throw ShowerBusinessError(failureMessage)
        }
        return url
    }
}

private struct TokenResponseDTO: Decodable {
    let accessToken: String
    let refreshToken: String
    let tokenType: String

    enum CodingKeys: String, CodingKey {
        case accessToken = "access_token"
        case refreshToken = "refresh_token"
        case tokenType = "token_type"
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        accessToken = try container.decodeIfPresent(String.self, forKey: .accessToken) ?? ""
        refreshToken = try container.decodeIfPresent(String.self, forKey: .refreshToken) ?? ""
        tokenType = try container.decodeIfPresent(String.self, forKey: .tokenType) ?? ""
    }
}

private struct MeResponseDTO: Decodable {
    let subject: String
    let username: String
    let name: String

    enum CodingKeys: String, CodingKey {
        case subject
        case username
        case name
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        subject = try container.decodeIfPresent(String.self, forKey: .subject) ?? ""
        username = try container.decodeIfPresent(String.self, forKey: .username) ?? ""
        name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
    }
}