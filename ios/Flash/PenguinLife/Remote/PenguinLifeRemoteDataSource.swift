import Foundation

/// 胖乖生活远端数据源：网关端点薄封装。
///
/// 统一职责：body token 自动附加（调用方已传 `token` 字段时不覆盖；支付链截取模式经
/// `tokenOverride` 覆盖）与传输错误包装（非取消异常统一转为 `Result.failure`）。
final class PenguinLifeRemoteDataSource {
    private let api: PenguinLifeApiClient
    private let sessionHolder: PenguinLifeSessionHolder

    init(api: PenguinLifeApiClient, sessionHolder: PenguinLifeSessionHolder) {
        self.api = api
        self.sessionHolder = sessionHolder
    }

    func sendCode(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathSendCode, fields: fields)
    }

    func userReg(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathUserReg, fields: fields)
    }

    func userInfo(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathUserInfo, fields: fields)
    }

    func userBalance(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathUserBalance, fields: fields)
    }

    func userRelease(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathUserRelease, fields: fields)
    }

    func orderList(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathOrderList, fields: fields)
    }

    func orderDetail(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathOrderDetail, fields: fields, tokenOverride: tokenOverride)
    }

    func goodsNormalDetails(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathGoodsNormalDetails, fields: fields)
    }

    func goodsNormalSkus(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathGoodsNormalSkus, fields: fields)
    }

    func shopOutlineV2(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathShopOutlineV2, fields: fields)
    }

    func checkUserIsRisk(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathCheckUserIsRisk, fields: fields)
    }

    func isCheckLocation(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathIsCheckLocation, fields: fields)
    }

    func afterPay(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathAfterPay, fields: fields)
    }

    func addUserAfterPayChannel(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathAddUserAfterPayChannel, fields: fields)
    }

    func goodsScanV2(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathGoodsScanV2, fields: fields)
    }

    func goodsWaterUnlock(
        fields: [String: String],
        risk: PenguinLifeOrderRisk
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(
            path: PenguinLifeApiConfig.pathGoodsWaterUnlock,
            fields: fields,
            context: PenguinLifeRequestContext(orderRisk: risk)
        )
    }

    func machineMsgSync(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathMachineMsgSync, fields: fields)
    }

    func goodsWaterSync(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathGoodsWaterSync, fields: fields)
    }

    func goodsEndWater(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathGoodsEndWater, fields: fields)
    }

    func orderAfterPayCreating(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathOrderAfterPayCreating, fields: fields)
    }

    func orderSync(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathOrderSync, fields: fields)
    }

    func goodsAttachListV3(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathGoodsAttachListV3, fields: fields)
    }

    func tradePreviewV4(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathTradePreviewV4, fields: fields, tokenOverride: tokenOverride)
    }

    func tradeCreate(
        fields: [String: String],
        risk: PenguinLifeOrderRisk,
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(
            path: PenguinLifeApiConfig.pathTradeCreate,
            fields: fields,
            context: PenguinLifeRequestContext(tokenOverride: tokenOverride, orderRisk: risk)
        )
    }

    func payChannelPrePay(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathPayChannelPrepay, fields: fields, tokenOverride: tokenOverride)
    }

    func payChannelAgainPay(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathPayChannelAgainPay, fields: fields, tokenOverride: tokenOverride)
    }

    func payUnifyPrepay(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathPayUnifyPrepay, fields: fields, tokenOverride: tokenOverride)
    }

    func payUnifyPay(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathPayUnifyPay, fields: fields, tokenOverride: tokenOverride)
    }

    func orderPayStatus(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathOrderPayStatus, fields: fields, tokenOverride: tokenOverride)
    }

    func machineSync(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathMachineSync, fields: fields, tokenOverride: tokenOverride)
    }

    func machineDeviceIsStart(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(
            path: PenguinLifeApiConfig.pathMachineDeviceIsStart,
            fields: fields,
            tokenOverride: tokenOverride
        )
    }

    func tradeCombineDetail(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathCombineDetail, fields: fields, tokenOverride: tokenOverride)
    }

    func tradeCheckDeviceStatus(fields: [String: String]) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(path: PenguinLifeApiConfig.pathTradeCheckDeviceStatus, fields: fields)
    }

    func tradeDeviceFindFault(
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(
            path: PenguinLifeApiConfig.pathTradeDeviceFindFault,
            fields: fields,
            tokenOverride: tokenOverride
        )
    }

    private func call(
        path: String,
        fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride? = nil
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        await call(
            path: path,
            fields: fields,
            context: PenguinLifeRequestContext(tokenOverride: tokenOverride)
        )
    }

    private func call(
        path: String,
        fields: [String: String],
        context: PenguinLifeRequestContext
    ) async -> Result<PenguinLifeApiEnvelope, Error> {
        let bodyFields = withToken(fields, tokenOverride: context.tokenOverride)
        do {
            let envelope = try await api.post(path: path, fields: bodyFields, context: context)
            return .success(envelope)
        } catch is CancellationError {
            return .failure(CancellationError())
        } catch {
            return .failure(error)
        }
    }

    private func withToken(
        _ fields: [String: String],
        tokenOverride: PenguinLifeTokenOverride?
    ) -> [String: String] {
        let token = tokenOverride?.token ?? sessionHolder.session.token
        if !token.isEmpty && fields[PenguinLifeApiConfig.headerToken] == nil {
            var merged = fields
            merged[PenguinLifeApiConfig.headerToken] = token
            return merged
        }
        return fields
    }
}