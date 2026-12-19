import Foundation

/// `goods/water/unlock` 成功信封 `data`。
struct PenguinLifeWaterUnlockDto: Decodable {
    let msgId: String?
    let orderNo: String?

    private enum CodingKeys: String, CodingKey {
        case msgId, orderNo
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        msgId = container.flashString(.msgId)
        orderNo = container.flashString(.orderNo)
    }
}

/// `machine/msg/sync` 成功信封 `data`。
struct PenguinLifeWaterMsgSyncDto: Decodable {
    let state: String?
    let code: String?

    private enum CodingKeys: String, CodingKey {
        case state, code
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        state = container.flashString(.state)
        code = container.flashString(.code)
    }
}

/// `goods/water/sync` 成功信封 `data`。
struct PenguinLifeWaterSyncDto: Decodable {
    let status: Int?
    let workStatus: Int?
    let amount: String?
    let identify: String?

    private enum CodingKeys: String, CodingKey {
        case status, workStatus, amount, identify
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        status = container.flashInt(.status)
        workStatus = container.flashInt(.workStatus)
        amount = container.flashString(.amount)
        identify = container.flashString(.identify)
    }
}

/// `order/afterPay/creating` 成功信封 `data`。
struct PenguinLifeAfterPayCreatingDto: Decodable {
    let orderId: String?
    let orderNo: String?
    let orderStatus: Int?
    let payType: String?

    private enum CodingKeys: String, CodingKey {
        case orderId, orderNo, orderStatus, payType
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        orderId = container.flashString(.orderId)
        orderNo = container.flashString(.orderNo)
        orderStatus = container.flashInt(.orderStatus)
        payType = container.flashString(.payType)
    }
}

/// `order/sync` 成功信封 `data`。
struct PenguinLifeOrderSyncDto: Decodable {
    let code: String?
    let messageId: String?

    private enum CodingKeys: String, CodingKey {
        case code, messageId
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        code = container.flashString(.code)
        messageId = container.flashString(.messageId)
    }
}

extension PenguinLifeApiEnvelope {
    /// 解码可选 `data`：成功信封下缺失或为 null 返回 nil；解析失败归为传输错误。
    func requireOptionalData<T: Decodable>(_ type: T.Type) throws -> T? {
        try requireSuccess()
        guard let data, data != .null else {
            return nil
        }
        do {
            return try PenguinLifeJson.decode(type, from: data)
        } catch {
            throw PenguinLifeError.network("响应数据解析失败")
        }
    }
}