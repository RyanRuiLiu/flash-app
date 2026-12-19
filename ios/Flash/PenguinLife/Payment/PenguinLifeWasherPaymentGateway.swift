import Foundation

/// 洗衣机支付网关；生产为支付宝实现，测试替换为假实现。
protocol PenguinLifeWasherPaymentGateway {
    func pay(orderInfo: String) async -> PenguinLifeWasherPaymentResult
}

/// 支付结果；`cancelled` 必须保留订单并允许再次支付。
enum PenguinLifeWasherPaymentResult: Equatable {
    case success
    case cancelled
    case failed(message: String?)
}