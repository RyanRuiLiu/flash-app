import Foundation

/// 截取模式支付链 token 提供者：解析目标机绑定条目并逐个领取池会话 token。
///
/// 目标机未绑定或绑定形态不可用（非 NQT/IMEI）时，以设备 IMEI 自动绑定
/// （绑定接口幂等：已绑条目为服务端更新，无重复条目），零预绑定亦可下单。
/// 条目解析只做一次，后续领取仅调 machine/select；星火会话失效（信封 401）
/// 时以已存账密自动重登一次后重试；失败 message 均为用户文案。
final class XinghuoWasherPayTokenProvider: WasherPayTokenProvider {
    private let logger = FlashLogger(name: "XinghuoWasherPayTokenProvider")
    private let repository: XinghuoRepository
    private let remote: XinghuoRemoteDataSource

    init(repository: XinghuoRepository, remote: XinghuoRemoteDataSource) {
        self.repository = repository
        self.remote = remote
    }

    func isInterceptionEnabled() -> Bool {
        repository.settings.enabled
    }

    func prepareTokenSource(
        goodsId: String,
        imei: String?,
        orgId: String?,
        deviceName: String?
    ) async -> Result<WasherPayTokenSource, Error> {
        do {
            let source = try await buildTokenSource(
                goodsId: goodsId,
                imei: imei,
                orgId: orgId,
                deviceName: deviceName
            )
            return .success(source)
        } catch is CancellationError {
            return .failure(CancellationError())
        } catch {
            return .failure(Self.userFacingError(error))
        }
    }

    /// 解析目标机绑定条目一次，返回可重复领取会话的源。
    private func buildTokenSource(
        goodsId: String,
        imei: String?,
        orgId: String?,
        deviceName: String?
    ) async throws -> WasherPayTokenSource {
        let boundEntryId: Int64
        if let existing = try await findBoundEntryId(goodsId: goodsId) {
            boundEntryId = existing
        } else {
            boundEntryId = try await bindMachine(
                goodsId: goodsId,
                imei: imei,
                orgId: orgId,
                deviceName: deviceName
            ).id
        }
        return XinghuoWasherPayTokenSource(provider: self, entryId: boundEntryId)
    }

    /// 以绑定条目领取一个池会话 token。
    fileprivate func acquireSessionToken(entryId: Int64) async -> Result<String, Error> {
        do {
            let envelope = try await authorized { await self.remote.machineSelect(id: entryId) }
            let session: XinghuoMachineSessionDto = try envelope.requireData(XinghuoMachineSessionDto.self)
            guard session.token.trimmedNonBlank != nil else {
                throw XinghuoError.business(Self.sessionEmptyMessage)
            }
            OperationTrace.subEvent(
                logger,
                "xinghuo-machine-select",
                "success",
                "xinghuo machine session acquired entryId=\(entryId)"
            )
            return .success(session.token)
        } catch is CancellationError {
            return .failure(CancellationError())
        } catch {
            return .failure(Self.userFacingError(error))
        }
    }

    /// 清单中目标机且绑定形态可用（NQT/IMEI）的条目 id；不存在返回 nil。
    private func findBoundEntryId(goodsId: String) async throws -> Int64? {
        let envelope = try await authorized { await self.remote.machineList() }
        let list: XinghuoMachineListDto = try envelope.requireData(XinghuoMachineListDto.self)
        let entryId = list.list.first { item in
            item.machineId == goodsId && Self.bindableCodeTypes.contains(item.codeType)
        }?.id
        OperationTrace.subEvent(
            logger,
            "xinghuo-machine-list",
            entryId != nil ? "success" : nil,
            "xinghuo machine list goodsId=\(goodsId) boundEntryId=\(entryId.map(String.init) ?? "null")"
        )
        return entryId
    }

    /// 以 IMEI 形态绑定目标机（已绑条目为服务端幂等更新），返回绑定条目。
    private func bindMachine(
        goodsId: String,
        imei: String?,
        orgId: String?,
        deviceName: String?
    ) async throws -> XinghuoMachineBoundDto {
        guard let imei, imei.trimmedNonBlank != nil else {
            throw XinghuoError.business(Self.missingImeiMessage)
        }
        let name: String
        if let deviceName, deviceName.trimmedNonBlank != nil {
            name = deviceName
        } else {
            name = Self.bindNameFallback + String(goodsId.suffix(Self.bindNameTailLength))
        }
        let request = XinghuoMachineBindRequest(
            name: name,
            machineId: goodsId,
            category: Self.categoryWasher,
            shopId: orgId ?? "",
            codeType: Self.codeTypeImei,
            codeValue: imei
        )
        let envelope = try await authorized { await self.remote.machineBind(request: request) }
        let bound: XinghuoMachineBoundDto = try envelope.requireData(XinghuoMachineBoundDto.self)
        OperationTrace.subEvent(
            logger,
            "xinghuo-machine-bind",
            "success",
            "xinghuo machine bound goodsId=\(goodsId) entryId=\(bound.id)"
        )
        return bound
    }

    /// 信封 401 时以已存账密重登一次后重试；业务失败以服务端文案抛出。
    private func authorized(
        _ block: () async -> Result<XinghuoEnvelope, Error>
    ) async throws -> XinghuoEnvelope {
        let envelope = try unwrapTransport(await block())
        let finalEnvelope: XinghuoEnvelope
        if envelope.isUnauthorized {
            do {
                _ = try await repository.refreshSessionToken()
                finalEnvelope = try unwrapTransport(await block())
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let message = xinghuoUserMessage(error)
                throw XinghuoError.business(message.isEmpty ? Self.relaunchFailedMessage : message)
            }
        } else {
            finalEnvelope = envelope
        }
        try finalEnvelope.requireOk()
        return finalEnvelope
    }

    /// 传输失败统一转用户文案；业务失败（含 401）交由调用方判定。
    private func unwrapTransport(_ result: Result<XinghuoEnvelope, Error>) throws -> XinghuoEnvelope {
        switch result {
        case .success(let envelope):
            return envelope
        case .failure(let error):
            if error is CancellationError {
                throw CancellationError()
            }
            throw XinghuoError.business(xinghuoUserMessage(error))
        }
    }

    /// 对外失败错误统一携带用户文案：业务失败保留原文，其余归为网络文案。
    private static func userFacingError(_ error: Error) -> XinghuoError {
        if let xinghuoError = error as? XinghuoError, case .business = xinghuoError {
            return xinghuoError
        }
        return .business(xinghuoUserMessage(error))
    }

    private static let codeTypeNqt = "NQT"
    private static let codeTypeImei = "IMEI"
    private static let bindableCodeTypes: Set<String> = [codeTypeNqt, codeTypeImei]
    private static let bindNameFallback = "洗衣机"
    private static let bindNameTailLength = 4
    private static let categoryWasher = "洗衣机"
    private static let missingImeiMessage = "设备信息缺少 IMEI，无法自动绑定星火助手"
    private static let sessionEmptyMessage = "获取洗衣会话失败，请重试"
    private static let relaunchFailedMessage = "星火助手登录失效，请重新登录"
}

/// 已解析绑定条目的池会话源：每次领取均向星火侧 machine/select 取一个新会话 token。
private final class XinghuoWasherPayTokenSource: WasherPayTokenSource {
    private let provider: XinghuoWasherPayTokenProvider
    private let entryId: Int64

    init(provider: XinghuoWasherPayTokenProvider, entryId: Int64) {
        self.provider = provider
        self.entryId = entryId
    }

    func acquireToken() async -> Result<String, Error> {
        await provider.acquireSessionToken(entryId: entryId)
    }
}