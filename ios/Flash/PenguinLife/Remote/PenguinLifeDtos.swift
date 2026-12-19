import Foundation

/// `goods/attachList/v3` 成功信封 `data[]` 单项。
struct PenguinLifeWasherAttachItemDto: Decodable {
    let goodsId: Int64
    let skuId: Int64
    let categoryCode: String?
    let categoryName: String?
    let name: String?
    let price: String?
    let isDefault: Bool
    let copies: Int
    let description: String?

    private enum CodingKeys: String, CodingKey {
        case goodsId, skuId, categoryCode, categoryName, name, price, isDefault, copies, description
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        goodsId = try container.flashRequiredInt64(.goodsId)
        skuId = try container.flashRequiredInt64(.skuId)
        categoryCode = container.flashString(.categoryCode)
        categoryName = container.flashString(.categoryName)
        name = container.flashString(.name)
        price = container.flashString(.price)
        isDefault = container.flashBool(.isDefault) ?? false
        copies = container.flashInt(.copies) ?? 1
        description = container.flashString(.description)
    }
}

/// `trade/preview/v4` 的单个商品项。
struct PenguinLifeWasherPreviewItemDto: Decodable {
    let goodsId: Int64
    let skuId: Int64
    let skuName: String?
    let goodsCategory: String?
    let amount: String?
    let num: Int?
    let realPrice: String?
    let skuNameForOther: String?

    private enum CodingKeys: String, CodingKey {
        case goodsId, skuId, skuName, goodsCategory, amount, num, realPrice, skuNameForOther
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        goodsId = try container.flashRequiredInt64(.goodsId)
        skuId = try container.flashRequiredInt64(.skuId)
        skuName = container.flashString(.skuName)
        goodsCategory = container.flashString(.goodsCategory)
        amount = container.flashString(.amount)
        num = container.flashInt(.num)
        realPrice = container.flashString(.realPrice)
        skuNameForOther = container.flashString(.skuNameForOther)
    }
}

/// `trade/preview/v4` 成功信封 `data`。
struct PenguinLifeWasherPreviewDto: Decodable {
    let tradeType: Int
    let originPrice: String?
    let discountPrice: String?
    let realPrice: String?
    let items: [PenguinLifeWasherPreviewItemDto]
    let promotions: [JSONValue]

    private enum CodingKeys: String, CodingKey {
        case tradeType, originPrice, discountPrice, realPrice, items, promotions
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        tradeType = container.flashInt(.tradeType) ?? 1
        originPrice = container.flashString(.originPrice)
        discountPrice = container.flashString(.discountPrice)
        realPrice = container.flashString(.realPrice)
        items = (try? container.decodeIfPresent([PenguinLifeWasherPreviewItemDto].self, forKey: .items)) ?? []
        promotions = (try? container.decodeIfPresent([JSONValue].self, forKey: .promotions)) ?? []
    }
}

/// `tradeCreateResultDtos[]` 单项。
struct PenguinLifeWasherSubOrderDto: Decodable {
    let tradeType: Int
    let tradeNo: String
    let orderId: String

    private enum CodingKeys: String, CodingKey {
        case tradeType, tradeNo, orderId
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        tradeType = container.flashInt(.tradeType) ?? 1
        tradeNo = container.flashString(.tradeNo) ?? ""
        orderId = container.flashString(.orderId) ?? ""
    }
}

/// `trade/create` 成功信封 `data`。组合单时 `tradeNo` 是 combineNo，`tradeCreateResultDtos` 为子订单。
struct PenguinLifeWasherCreateDto: Decodable {
    let tradeType: Int
    let tradeNo: String
    let orderId: String?
    let tradeCreateResultDtos: [PenguinLifeWasherSubOrderDto]

    /// 组合单号；主 SKU 为 nil。
    var combineNo: String? {
        guard tradeType == 2, !tradeNo.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            return nil
        }
        return tradeNo
    }

    private enum CodingKeys: String, CodingKey {
        case tradeType, tradeNo, orderId, tradeCreateResultDtos
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        tradeType = container.flashInt(.tradeType) ?? 1
        tradeNo = container.flashString(.tradeNo) ?? ""
        orderId = container.flashString(.orderId)
        tradeCreateResultDtos =
            (try? container.decodeIfPresent([PenguinLifeWasherSubOrderDto].self, forKey: .tradeCreateResultDtos)) ?? []
    }
}

/// `trade/combine/detail.tradeOrders[].oldOrder`。
struct PenguinLifeWasherOldOrderDto: Decodable {
    let orderStatus: Int?

    private enum CodingKeys: String, CodingKey {
        case orderStatus
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        orderStatus = container.flashInt(.orderStatus)
    }
}

/// `trade/combine/detail.tradeOrders[].tradeOrderItems[]` 单项；`order/detail.tradeOrderItem[]` 复用。
struct PenguinLifeWasherCombineItemDto: Decodable {
    let goodsCategory: String?
    let skuName: String?
    let skuInfo: JSONValue?
    let realPrice: String?
    let compleTime: String?

    private enum CodingKeys: String, CodingKey {
        case goodsCategory, skuName, skuInfo, realPrice, compleTime
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        goodsCategory = container.flashString(.goodsCategory)
        skuName = container.flashString(.skuName)
        skuInfo = try? container.decodeIfPresent(JSONValue.self, forKey: .skuInfo)
        realPrice = container.flashString(.realPrice)
        compleTime = container.flashString(.compleTime)
    }
}

/// `trade/combine/detail.tradeOrders[]` 单项。
struct PenguinLifeWasherCombineOrderDto: Decodable {
    let orderNo: String
    let orderType: Int?
    let status: Int?
    let oldOrder: PenguinLifeWasherOldOrderDto?
    let tradeOrderItems: [PenguinLifeWasherCombineItemDto]
    let realPrice: String?

    private enum CodingKeys: String, CodingKey {
        case orderNo, orderType, status, oldOrder, tradeOrderItems, realPrice
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        orderNo = container.flashString(.orderNo) ?? ""
        orderType = container.flashInt(.orderType)
        status = container.flashInt(.status)
        oldOrder = try? container.decodeIfPresent(PenguinLifeWasherOldOrderDto.self, forKey: .oldOrder)
        tradeOrderItems =
            (try? container.decodeIfPresent([PenguinLifeWasherCombineItemDto].self, forKey: .tradeOrderItems)) ?? []
        realPrice = container.flashString(.realPrice)
    }
}

/// `trade/combine/detail` 成功信封 `data`。
struct PenguinLifeWasherCombineDetailDto: Decodable {
    let tradeOrders: [PenguinLifeWasherCombineOrderDto]

    private enum CodingKeys: String, CodingKey {
        case tradeOrders
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        tradeOrders =
            (try? container.decodeIfPresent([PenguinLifeWasherCombineOrderDto].self, forKey: .tradeOrders)) ?? []
    }
}

/// `order/detail` 成功信封 `data`。
struct PenguinLifeWasherOrderDto: Decodable {
    let id: String?
    let orderNo: String?
    let orderType: Int?
    let orderStatus: Int?
    let completeTime: String?
    let markMinutes: Int?
    let machineFunctionName: String?
    let payPrice: String?
    let tradeOrderItem: [PenguinLifeWasherCombineItemDto]

    private enum CodingKeys: String, CodingKey {
        case id, orderNo, orderType, orderStatus, completeTime, markMinutes, machineFunctionName, payPrice
        case tradeOrderItem
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = container.flashString(.id)
        orderNo = container.flashString(.orderNo)
        orderType = container.flashInt(.orderType)
        orderStatus = container.flashInt(.orderStatus)
        completeTime = container.flashString(.completeTime)
        markMinutes = container.flashInt(.markMinutes)
        machineFunctionName = container.flashString(.machineFunctionName)
        payPrice = container.flashString(.payPrice)
        tradeOrderItem =
            (try? container.decodeIfPresent([PenguinLifeWasherCombineItemDto].self, forKey: .tradeOrderItem)) ?? []
    }
}

/// `payChannelRoute/prePay` 与 `againPay` 的渠道项。
struct PenguinLifeWasherPayChannelDto: Decodable {
    let method: Int
    let methodName: String?
    let defaultFlag: Bool
    let useStatus: Bool
    let sort: Int?

    private enum CodingKeys: String, CodingKey {
        case method, methodName, defaultFlag, useStatus, sort
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        method = try container.flashRequiredInt(.method)
        methodName = container.flashString(.methodName)
        defaultFlag = container.flashBool(.defaultFlag) ?? false
        useStatus = container.flashBool(.useStatus) ?? false
        sort = container.flashInt(.sort)
    }
}

/// `pay/unify/prePay` 成功信封 `data`。
struct PenguinLifeWasherPrePayDto: Decodable {
    let exist: Bool
    let prepayParam: String
    let payTypeList: [Int]?
    let payNo: String?
    let gateway: String?

    private enum CodingKeys: String, CodingKey {
        case exist, prepayParam, payTypeList, payNo, gateway
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        exist = container.flashBool(.exist) ?? false
        prepayParam = container.flashString(.prepayParam) ?? ""
        payTypeList = container.flashIntArray(.payTypeList)
        payNo = container.flashString(.payNo)
        gateway = container.flashString(.gateway)
    }
}

/// `pay/unify/pay` 成功信封 `data`。
struct PenguinLifeWasherPayDto: Decodable {
    let orderId: String?
    let orderNo: String?

    private enum CodingKeys: String, CodingKey {
        case orderId, orderNo
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        orderId = container.flashString(.orderId)
        orderNo = container.flashString(.orderNo)
    }
}

/// `trade/check_device_status` 成功信封 `data`。
struct PenguinLifeWasherHealthDto: Decodable {
    let msgId: String?
    let health: Bool
    let faultDesc: String?

    private enum CodingKeys: String, CodingKey {
        case msgId, health, faultDesc
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        msgId = container.flashString(.msgId)
        health = container.flashBool(.health) ?? false
        faultDesc = container.flashString(.faultDesc)
    }
}

/// `goods/scan/v2` 成功信封 `data`（ScanV2Bean）。
struct PenguinLifeScanV2Dto: Decodable {
    let id: String
    let categoryCode: String
    let categoryName: String?

    private enum CodingKeys: String, CodingKey {
        case id, categoryCode, categoryName
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.flashRequiredString(.id)
        categoryCode = try container.flashRequiredString(.categoryCode)
        categoryName = container.flashString(.categoryName)
    }
}

/// `POST /goods/normal/details` 成功 `data`（设备域共用）。
struct PenguinLifeGoodsDetailDto: Decodable {
    let goodsId: Int64
    let name: String?
    let categoryCode: String?
    let orgId: Int64?
    let imei: String?
    let shopId: String?
    let machineId: String?
    let payment: String?
    let deviceErrorCode: String?
    let deviceErrorMsg: String?
    let extAttr: String?
    let supportAppUserFinish: Bool
    let payTypes: [Int]?
    let tradeMain: Int?
    let announcementContent: String?

    private enum CodingKeys: String, CodingKey {
        case goodsId, name, categoryCode, orgId, imei, shopId, machineId, payment, deviceErrorCode, deviceErrorMsg
        case extAttr, supportAppUserFinish, payTypes, tradeMain, announcementContent
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        goodsId = try container.flashRequiredInt64(.goodsId)
        name = container.flashString(.name)
        categoryCode = container.flashString(.categoryCode)
        orgId = container.flashInt64(.orgId)
        imei = container.flashString(.imei)
        shopId = container.flashString(.shopId)
        machineId = container.flashString(.machineId)
        payment = container.flashString(.payment)
        deviceErrorCode = container.flashString(.deviceErrorCode)
        deviceErrorMsg = container.flashString(.deviceErrorMsg)
        extAttr = container.flashString(.extAttr)
        supportAppUserFinish = container.flashBool(.supportAppUserFinish) ?? false
        payTypes = container.flashIntArray(.payTypes)
        tradeMain = container.flashInt(.tradeMain)
        announcementContent = container.flashString(.announcementContent)
    }
}

/// `POST /goods/normal/skus` 成功 `data[]` 单项（设备域共用）。
struct PenguinLifeGoodsSkuDto: Decodable {
    let skuId: Int64
    let name: String?
    let feature: String?
    let price: String?
    let discountPrice: String?
    let vipDiscountPrice: String?
    let unit: String?
    let extAttr: String?
    let attach: Int?
    let defaultModel: Bool?
    let scanAvailable: Bool?
    let stockState: Int?

    private enum CodingKeys: String, CodingKey {
        case skuId, name, feature, price, discountPrice, vipDiscountPrice, unit, extAttr, attach
        case defaultModel, scanAvailable, stockState
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        skuId = try container.flashRequiredInt64(.skuId)
        name = container.flashString(.name)
        feature = container.flashString(.feature)
        price = container.flashString(.price)
        discountPrice = container.flashString(.discountPrice)
        vipDiscountPrice = container.flashString(.vipDiscountPrice)
        unit = container.flashString(.unit)
        extAttr = container.flashString(.extAttr)
        attach = container.flashInt(.attach)
        defaultModel = container.flashBool(.defaultModel)
        scanAvailable = container.flashBool(.scanAvailable)
        stockState = container.flashInt(.stockState)
    }
}

/// `POST /shop/outline/v2` 成功 `data`。
struct PenguinLifeShopOutlineDto: Decodable {
    let lat: Double?
    let lng: Double?

    private enum CodingKeys: String, CodingKey {
        case lat, lng
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        lat = container.flashDouble(.lat)
        lng = container.flashDouble(.lng)
    }
}