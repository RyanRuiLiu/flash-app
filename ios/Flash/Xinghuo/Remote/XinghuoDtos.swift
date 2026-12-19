import Foundation

/// 星火助手登录请求体。
struct XinghuoLoginRequest: Encodable, Equatable {
    let account: String
    let password: String
}

/// `machine/list` 条目：星火侧常用设备（`machine_id` 与胖乖 goodsId 同一 id 空间）。
struct XinghuoMachineItemDto: Decodable, Equatable {
    let id: Int64
    let machineId: String
    let shopId: String
    let codeType: String

    private enum CodingKeys: String, CodingKey {
        case id
        case machineId = "machine_id"
        case shopId = "shop_id"
        case codeType = "code_type"
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.flashRequiredInt64(.id)
        machineId = container.flashString(.machineId) ?? ""
        shopId = container.flashString(.shopId) ?? ""
        codeType = container.flashString(.codeType) ?? ""
    }
}

/// `machine/list` 成功信封 `data`。
struct XinghuoMachineListDto: Decodable, Equatable {
    let list: [XinghuoMachineItemDto]

    private enum CodingKeys: String, CodingKey {
        case list
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let raw = (try? container.decode([JSONValue].self, forKey: .list)) ?? []
        list = raw.compactMap { try? PenguinLifeJson.decode(XinghuoMachineItemDto.self, from: $0) }
    }
}

/// `machine/select` 请求体：唤醒星火侧绑定的常用设备。
struct XinghuoMachineSelectRequest: Encodable, Equatable {
    let id: Int64
}

/// `machine/bind` 请求体：以 IMEI 形态绑定常用设备（已绑条目为服务端幂等更新）。
struct XinghuoMachineBindRequest: Encodable, Equatable {
    let name: String
    let machineId: String
    let category: String
    let shopId: String
    let codeType: String
    let codeValue: String

    private enum CodingKeys: String, CodingKey {
        case name
        case machineId = "machine_id"
        case category
        case shopId = "shop_id"
        case codeType = "code_type"
        case codeValue = "code_value"
    }
}

/// `machine/bind` 成功信封 `data`：绑定条目 id（新增或更新后的条目）。
struct XinghuoMachineBoundDto: Decodable, Equatable {
    let id: Int64

    private enum CodingKeys: String, CodingKey {
        case id
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.flashRequiredInt64(.id)
    }
}

/// `machine/select` 会话对象（截取链路持 `token` 与 `shop_id`）。
struct XinghuoMachineSessionDto: Decodable, Equatable {
    let machineId: String
    let category: String?
    let shopId: String
    let token: String
    let qrUploadId: Int64

    private enum CodingKeys: String, CodingKey {
        case machineId = "machine_id"
        case category
        case shopId = "shop_id"
        case token
        case qrUploadId = "qr_upload_id"
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        machineId = container.flashString(.machineId) ?? ""
        category = container.flashString(.category)
        shopId = container.flashString(.shopId) ?? ""
        token = container.flashString(.token) ?? ""
        qrUploadId = container.flashInt64(.qrUploadId) ?? 0
    }
}