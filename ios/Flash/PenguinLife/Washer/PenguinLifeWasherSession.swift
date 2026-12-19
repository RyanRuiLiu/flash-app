import Foundation

/// 洗衣机选程序/支付流程的完整会话数据。
///
/// 所有阶段共享同一份选择与订单引用；状态只决定当前步骤。
struct PenguinLifeWasherSession: Equatable {
    let goodsId: String
    let deviceName: String
    let imei: String
    let device: PenguinLifeWasherDevice
    let skus: [PenguinLifeWasherSku]
    let attachItems: [PenguinLifeWasherAttachItem]
    var selectedSkuId: String? = nil
    var selectedAttachSkuIds: Set<String> = []
    var preview: PenguinLifeWasherPreview? = nil
    var createdOrder: PenguinLifeWasherCreatedOrder? = nil
    var washerOrder: PenguinLifeWasherOrderSnapshot? = nil
    /// 截取模式支付链会话 token（星火分配）；nil 走本人会话。进程内随会话存在。
    var payToken: String? = nil
    /// 支付方式；取价格后按渠道与实付金额确定。
    var payMethod: PenguinLifeWasherPayMethod? = nil

    var selectedSku: PenguinLifeWasherSku? {
        skus.first { $0.skuId == selectedSkuId }
    }

    var selectedAttachItems: [PenguinLifeWasherAttachItem] {
        attachItems.filter { selectedAttachSkuIds.contains($0.skuId) }
    }

    var payPrice: String? {
        preview?.realPrice ?? preview?.discountPrice
    }

    /// 选程序页本地估算金额；最终金额以服务端 preview 为准。
    var estimatedPrice: String? {
        penguinLifeWasherEstimatedPrice(sku: selectedSku, attachItems: selectedAttachItems)
    }

    /// 支付/支付状态查询使用的订单号：组合单用 combineNo。
    var paymentOrderNo: String {
        createdOrder?.combineNo ?? createdOrder?.tradeNo ?? ""
    }

    /// 启动确认使用的订单号：组合单用洗衣机子订单。
    var startOrderNo: String? {
        washerOrder?.orderNo ?? createdOrder?.tradeNo
    }

    /// 运行详情使用的订单 id：组合单用洗衣机子订单。
    var detailOrderId: String? {
        washerOrder?.orderId ?? createdOrder?.orderId ?? createdOrder?.tradeNo
    }
}

/// 洗衣机流程状态；UI 只观察状态，不在视图内推导。
enum PenguinLifeWasherSessionState: Equatable {
    case idle

    case loadingDevice(goodsId: String, deviceName: String)

    case selectingSku(
        session: PenguinLifeWasherSession,
        errorMessage: String? = nil,
        priceLoading: Bool = false,
        compareRunning: Bool = false,
        compareIndex: Int = 0,
        compareTotal: Int = 0,
        priceFailed: Bool = false,
        submittingLabel: String? = nil
    )

    case checkingDevice(session: PenguinLifeWasherSession)

    case checkingLocation(session: PenguinLifeWasherSession)

    case creatingOrder(session: PenguinLifeWasherSession)

    case paying(session: PenguinLifeWasherSession, payment: PenguinLifeWasherPrePay)

    /// 0 元单余额支付；无第三方 SDK 跳转。
    case payingBalance(session: PenguinLifeWasherSession)

    case pollingPayStatus(session: PenguinLifeWasherSession)

    case starting(session: PenguinLifeWasherSession)

    case loadingOrderDetail(session: PenguinLifeWasherSession)

    case running(session: PenguinLifeWasherSession, order: PenguinLifeWasherOrderSnapshot?, message: String? = nil)

    case completed(session: PenguinLifeWasherSession, order: PenguinLifeWasherOrderSnapshot)

    /// 仅整页无内容（设备加载失败）时出现；有设备内容的失败回 [selectingSku] + Toast。
    case failed(session: PenguinLifeWasherSession?, message: String)

    var session: PenguinLifeWasherSession? {
        switch self {
        case .idle, .loadingDevice, .failed:
            return nil
        case .selectingSku(let session, _, _, _, _, _, _, _):
            return session
        case .checkingDevice(let session),
            .checkingLocation(let session),
            .creatingOrder(let session),
            .paying(let session, _),
            .payingBalance(let session),
            .pollingPayStatus(let session),
            .starting(let session),
            .loadingOrderDetail(let session),
            .running(let session, _, _),
            .completed(let session, _):
            return session
        }
    }
}

/// 洗衣机流程用户文案。
enum PenguinLifeWasherSessionCopy {
    static let loadFailed = "设备信息加载失败，请重试"
    static let selectSku = "请先选择洗衣类型"
    static let previewFailed = "价格获取失败，请重试"
    static let priceMissing = "未获取到应付金额，请重试"
    static let noAlipay = "当前设备不支持支付宝支付"
    static let healthFailed = "设备当前不可用"
    static let healthTimeout = "设备状态检查超时，请重试"
    static let locationCheckFailed = "定位检查失败，请重试"
    static let locationRequired = "该设备需要位置信息，暂不支持"
    static let createFailed = "创建订单失败，请重试"
    static let combineDetailFailed = "订单信息解析失败，请重试"
    static let prepayFailed = "支付参数获取失败，请重试"
    static let payCancelled = "支付已取消，可继续支付"
    static let payFailed = "支付失败，请重试"
    static let payStatusTimeout = "支付结果确认中，请稍后重试"
    static let startFailed = "启动失败，请重试"
    static let detailFailed = "订单状态加载失败，可稍后刷新"
    static let washerStarted = "洗衣机已启动，可返回主页查看状态"
    static let washerDone = "本次洗衣已完成"
    static let washerFault = "设备异常"
    static let missingImei = "无法获取设备编号"

    /// 点击后、进入前台忙态前的提交态文案（执行中且按钮不可点，带省略号）。
    static let fetchingPrice = "获取价格中…"
    static let preparingPay = "准备支付中…"
    static let continuingPay = "继续支付中…"
}

/// 洗衣机支付方式；`payType` 为 `pay/unify` 系列接口的支付类型值。
enum PenguinLifeWasherPayMethod: String, Equatable {
    case alipay
    case balance

    var payType: String {
        switch self {
        case .alipay: return "13"
        case .balance: return "2"
        }
    }
}

extension PenguinLifeWasherPayChannel {
    var isUsableAlipay: Bool {
        method == 13 && useStatus
    }

    var isUsableBalance: Bool {
        method == 2 && useStatus
    }
}

/// 按实付金额与可用渠道选择支付方式：0 元单优先余额支付，其余优先支付宝。
/// 返回 nil 表示没有可用渠道。
func resolveWasherPayMethod(
    payPrice: String?,
    channels: [PenguinLifeWasherPayChannel]
) -> PenguinLifeWasherPayMethod? {
    let isZeroPrice = Decimal(string: payPrice ?? "") == .zero
    if isZeroPrice {
        if channels.contains(where: { $0.isUsableBalance }) {
            return .balance
        }
        return channels.contains(where: { $0.isUsableAlipay }) ? .alipay : nil
    }
    return channels.contains(where: { $0.isUsableAlipay }) ? .alipay : nil
}

/// 本地估算应付金额：洗衣 SKU（优先优惠价）+ 已选附加商品。
///
/// 最终金额仍以服务端 `trade/preview/v4` 为准；本地值只用于选程序页按钮。
func penguinLifeWasherEstimatedPrice(
    sku: PenguinLifeWasherSku?,
    attachItems: [PenguinLifeWasherAttachItem]
) -> String? {
    let skuPrice: String?
    if let discount = sku?.discountPrice, !discount.isEmpty {
        skuPrice = discount
    } else if let price = sku?.price, !price.isEmpty {
        skuPrice = price
    } else {
        skuPrice = nil
    }
    guard let skuPrice else { return nil }
    let rawValues = [skuPrice] + attachItems.map { $0.price ?? "" }
    var total = Decimal.zero
    for raw in rawValues {
        guard let value = Decimal(string: raw) else { return nil }
        total += value
    }
    var rounded = Decimal()
    var mutableTotal = total
    NSDecimalRound(&rounded, &mutableTotal, 2, .plain)
    return NSDecimalNumber(decimal: rounded).stringValue
}