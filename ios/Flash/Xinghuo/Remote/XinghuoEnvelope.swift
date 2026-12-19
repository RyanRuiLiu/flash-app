import Foundation

/// 星火助手响应信封；`code == 0` 为业务成功。
///
/// 服务端另以 `code == 401` 表示登录失效，语义处理在会话层。
struct XinghuoEnvelope: Decodable, Equatable {
    let code: Int
    let msg: String?
    let data: JSONValue?

    /// 是否做成了。
    var isOk: Bool {
        code == Self.codeOk
    }

    /// 登录失效。
    var isUnauthorized: Bool {
        code == Self.codeUnauthorized
    }

    /// 业务失败时抛出错误，`message` 为服务端文案；文案缺失时回落统一失败文案。
    func requireOk() throws {
        if !isOk {
            let serverMessage = msg ?? ""
            throw XinghuoError.business(serverMessage.isEmpty ? Self.failureMessage : serverMessage)
        }
    }

    /// 解码 `data`；缺载荷视为业务失败。
    func requireData<T: Decodable>(_ type: T.Type) throws -> T {
        guard let data, data != .null else {
            throw XinghuoError.business(Self.failureMessage)
        }
        do {
            return try PenguinLifeJson.decode(type, from: data)
        } catch {
            throw XinghuoError.network(Self.decodeFailureMessage)
        }
    }

    init(code: Int, msg: String? = nil, data: JSONValue? = nil) {
        self.code = code
        self.msg = msg
        self.data = data
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        code = try container.flashRequiredInt(.code)
        msg = container.flashString(.msg)
        if container.contains(.data) {
            data = try? container.decode(JSONValue.self, forKey: .data)
        } else {
            data = nil
        }
    }

    private enum CodingKeys: String, CodingKey {
        case code
        case msg
        case data
    }

    private static let codeOk = 0
    private static let codeUnauthorized = 401
    private static let failureMessage = "操作失败"
    private static let decodeFailureMessage = "响应数据解析失败"
}