import Combine
import Foundation

private struct PaymentAbort: Error {}

/// 测价/渠道失败：`userMessage` 为可直接展示的用户文案；价格任务静默处理，确认路径透出。
private struct PricingFailure: Error {
    let userMessage: String
    var isAuthFailure: Bool = false
}

/// 洗衣机选程序 → 支付 → 启动 → 运行详情的唯一状态机。
///
/// 所有迁移由 Repository 结果驱动；重复点击由 `paymentTask` 与主线程串行化防抖。
@MainActor
final class PenguinLifeWasherSessionCoordinator: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeWasherSessionCoordinator")
    private let deviceRepository: PenguinLifeDeviceRepository
    private let orderRepository: PenguinLifeWasherOrderRepository
    private let paymentGateway: PenguinLifeWasherPaymentGateway
    private let lastSkuStore: PenguinLifeWasherLastSkuStore
    private let payTokenProvider: WasherPayTokenProvider
    let runningOrderStore: PenguinLifeWasherRunningOrderStore

    /// 当前状态；UI 只观察。
    @Published private(set) var state: PenguinLifeWasherSessionState = .idle

    private var loadTask: Task<Void, Never>?
    private var paymentTask: Task<Void, Never>?
    private var priceTask: Task<Void, Never>?
    private var priceGeneration = 0

    init(
        deviceRepository: PenguinLifeDeviceRepository,
        orderRepository: PenguinLifeWasherOrderRepository,
        paymentGateway: PenguinLifeWasherPaymentGateway,
        lastSkuStore: PenguinLifeWasherLastSkuStore,
        payTokenProvider: WasherPayTokenProvider,
        runningOrderStore: PenguinLifeWasherRunningOrderStore
    ) {
        self.deviceRepository = deviceRepository
        self.orderRepository = orderRepository
        self.paymentGateway = paymentGateway
        self.lastSkuStore = lastSkuStore
        self.payTokenProvider = payTokenProvider
        self.runningOrderStore = runningOrderStore
    }

    // MARK: - 进入选程序页

    /// 进入选程序页：设备信息、SKU 与附加商品三路并发加载；token 由测价任务补缺失领取。
    func start(goodsId: String, imei: String, deviceName: String) {
        // 支付链进行中重进页面不重置状态机，避免在途支付结果被加载态覆盖。
        guard paymentTask == nil else { return }
        loadTask?.cancel()
        cancelPriceTask()
        state = .loadingDevice(goodsId: goodsId, deviceName: deviceName)
        loadTask = Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: "washer-load") {
                    await self.runLoad(goodsId: goodsId, imei: imei, deviceName: deviceName)
                }
            } catch {
                // 失败状态已由 abort 写入；取消不写状态。
            }
        }
    }

    private struct DeviceParts {
        let device: PenguinLifeWasherDevice
        let skus: [PenguinLifeWasherSku]
        let attachItems: [PenguinLifeWasherAttachItem]
    }

    private func runLoad(goodsId: String, imei: String, deviceName: String) async {
        guard !Task.isCancelled else { return }
        OperationTrace.subEvent(logger, "washer-load", nil, "washer load start goodsId=\(goodsId)")
        do {
            let parts = try await loadDeviceParts(goodsId: goodsId)
            guard !Task.isCancelled else { return }
            // 预选上次选中的洗衣类型（全局）；无记录时取第一个可扫码机型。
            let lastSkuName = lastSkuStore.lastSkuName
            let defaultSku =
                parts.skus.first { $0.name == lastSkuName && $0.scanAvailable }
                ?? parts.skus.first { $0.scanAvailable }
                ?? parts.skus.first
            let session = PenguinLifeWasherSession(
                goodsId: goodsId,
                deviceName: parts.device.name ?? deviceName,
                imei: parts.device.imei ?? imei,
                device: parts.device,
                skus: parts.skus,
                attachItems: parts.attachItems,
                selectedSkuId: defaultSku?.skuId
            )
            // 取消后的旧任务不得覆盖新任务的加载态（goodsId 已被新任务改写）。
            if case .loadingDevice(let currentGoodsId, _) = state, currentGoodsId == goodsId {
                state = .selectingSku(session: session)
                OperationTrace.outcome(logger, "success", "washer load ready goodsId=\(goodsId)")
                launchPriceJob()
            }
        } catch {
            // 失败状态已由 abort 写入。
        }
    }

    /// 设备加载三要素并行：details 快照、SKU 列表、附加商品列表（均失败即整次失败）。
    private func loadDeviceParts(goodsId: String) async throws -> DeviceParts {
        async let deviceTask = deviceRepository.fetchWasherDevice(goodsId: goodsId)
        async let skusTask = deviceRepository.fetchWasherSkus(goodsId: goodsId)
        async let attachTask = deviceRepository.fetchWasherAttachItems(goodsId: goodsId)
        do {
            let device = try await deviceTask
            let skus = try await skusTask
            let attach = try await attachTask
            return DeviceParts(device: device, skus: skus, attachItems: attach)
        } catch {
            if Task.isCancelled { throw CancellationError() }
            let message = penguinLifeBusinessMessageOrNull(error) ?? PenguinLifeWasherSessionCopy.loadFailed
            try abort(nil, message, error: error)
        }
    }

    // MARK: - 选择

    /// 选择洗衣类型；保留池会话 token（同账号重测），测价与渠道随选择重建。
    func selectSku(skuId: String) {
        // 支付链从确认点击起贯穿 SelectingSku 相位：期间改选择会被建单覆盖。
        guard paymentTask == nil,
              case .selectingSku(let current, _, _, _, _, _, _, _) = state,
              let sku = current.skus.first(where: { $0.skuId == skuId }),
              // 重复点击已选中的洗衣类型不重置价格与账号搜索。
              skuId != current.selectedSkuId
        else { return }
        // 选择变化即放弃未支付旧单（服务端自动过期，不会扣款）：确保按新选择重新建单。
        if let abandoned = current.createdOrder {
            OperationTrace.event(
                logger: logger,
                action: "washer-order-abandon",
                category: "process",
                outcome: nil,
                message: "washer order abandoned tradeNo=\(abandoned.tradeNo)"
            )
        }
        var session = current
        session.selectedSkuId = skuId
        if (sku.attach ?? 0) == 0 {
            session.selectedAttachSkuIds = []
        }
        session.preview = nil
        session.createdOrder = nil
        session.washerOrder = nil
        session.payMethod = nil
        state = .selectingSku(session: session)
        if let name = sku.name {
            lastSkuStore.store(skuName: name)
        }
        OperationTrace.event(
            logger: logger,
            action: "washer-select-sku",
            category: "process",
            outcome: "success",
            message: "washer sku selected skuId=\(skuId)"
        )
        launchPriceJob()
    }

    /// 勾选/取消附加商品；默认全部不勾选，每品类固定 1 份规格。
    func toggleAttach(attachSkuId: String) {
        // 同 selectSku：支付链进行中改选择会被建单覆盖。
        guard paymentTask == nil,
              case .selectingSku(let current, _, _, _, _, _, _, _) = state,
              let item = current.attachItems.first(where: { $0.skuId == attachSkuId }),
              let attach = current.selectedSku?.attach,
              attach != 0
        else { return }
        let wasSelected = current.selectedAttachSkuIds.contains(attachSkuId)
        let categorySkuIds = Set(
            current.attachItems
                .filter { $0.categoryCode == item.categoryCode }
                .map { $0.skuId }
        )
        var selected = current.selectedAttachSkuIds
        if wasSelected {
            selected.remove(attachSkuId)
        } else {
            selected.subtract(categorySkuIds)
            selected.insert(attachSkuId)
        }
        guard selected != current.selectedAttachSkuIds else { return }
        // 选择变化即放弃未支付旧单（服务端自动过期）：确保按新选择重新建单。
        var session = current
        session.selectedAttachSkuIds = selected
        session.preview = nil
        session.createdOrder = nil
        session.washerOrder = nil
        session.payMethod = nil
        state = .selectingSku(session: session)
        OperationTrace.event(
            logger: logger,
            action: "washer-toggle-attach",
            category: "process",
            outcome: "success",
            message: "washer attach item toggled attachSkuId=\(attachSkuId) selected=\(selected.contains(attachSkuId))"
        )
        launchPriceJob()
    }

    // MARK: - 确认下单与支付

    /// 确认下单；已有订单时转为继续支付，绝不重复建单。
    func confirmAndPay() {
        guard paymentTask == nil,
              case .selectingSku(let session, _, _, _, _, _, let priceFailed, _) = state
        else { return }
        if session.selectedSku == nil {
            fail(session, PenguinLifeWasherSessionCopy.selectSku)
        } else if priceFailed && session.preview == nil {
            retryPrice()
        } else if session.createdOrder != nil {
            markSubmitting(session, PenguinLifeWasherSessionCopy.continuingPay)
            retryPay()
        } else {
            markSubmitting(
                session,
                session.preview != nil
                    ? PenguinLifeWasherSessionCopy.preparingPay
                    : PenguinLifeWasherSessionCopy.fetchingPrice
            )
            launchPayment(action: "washer-payment") { [weak self] in
                guard let self else { return }
                try await self.pay(session: session)
            }
        }
    }

    /// 比价失败后仅重新测价，不建单；成功回确认态，失败保持重试态并提示。
    func retryPrice() {
        guard paymentTask == nil, priceTask == nil else { return }
        guard case .selectingSku(let session, _, _, _, _, _, true, _) = state,
              session.selectedSku != nil,
              session.preview == nil
        else { return }
        markSubmitting(session, PenguinLifeWasherSessionCopy.fetchingPrice)
        launchPriceOperation { [weak self] in
            guard let self else { return }
            await self.priceRetryBody(session: session)
        }
    }

    private func priceRetryBody(session: PenguinLifeWasherSession) async {
        do {
            try await OperationTrace.run(logger: logger, action: "washer-price-retry") {
                OperationTrace.subEvent(logger, "washer-price-retry", nil, "washer price retry start")
                do {
                    let priced = try await ensurePriced(session)
                    publishRetryPrice(captured: session, priced: priced)
                    OperationTrace.outcome(logger, "success", "washer price retry ready")
                } catch let failure as PricingFailure {
                    failPriceRetry(captured: session, message: failure.userMessage)
                    OperationTrace.failure(logger, failure, "washer price retry failed")
                }
            }
        } catch {
            // 取消：不写回状态。
        }
    }

    /// 重测成功：清除提交态与失败标记，回就绪态。
    private func publishRetryPrice(captured: PenguinLifeWasherSession, priced: PenguinLifeWasherSession) {
        guard !Task.isCancelled else { return }
        guard case .selectingSku(let current, let errorMessage, _, _, _, _, _, _) = state,
              current == captured
        else { return }
        state = .selectingSku(
            session: priced,
            errorMessage: errorMessage,
            priceLoading: false,
            compareRunning: false,
            compareIndex: 0,
            compareTotal: 0,
            priceFailed: false,
            submittingLabel: nil
        )
    }

    /// 重测失败：保持重试态并透出用户文案（Toast 反馈）。
    private func failPriceRetry(captured: PenguinLifeWasherSession, message: String) {
        guard !Task.isCancelled else { return }
        guard case .selectingSku(let current, _, _, _, _, _, _, _) = state,
              current == captured
        else { return }
        state = .selectingSku(
            session: current,
            errorMessage: message,
            priceLoading: false,
            compareRunning: false,
            compareIndex: 0,
            compareTotal: 0,
            priceFailed: true,
            submittingLabel: nil
        )
    }

    /// 点击瞬间写入提交态；进入前台忙态后由忙态文案接管，失败回选程序页时自动清除。
    private func markSubmitting(_ session: PenguinLifeWasherSession, _ label: String) {
        guard case .selectingSku(let current, let errorMessage, let priceLoading, let compareRunning, let compareIndex, let compareTotal, let priceFailed, _) = state,
              current == session
        else { return }
        state = .selectingSku(
            session: current,
            errorMessage: errorMessage,
            priceLoading: priceLoading,
            compareRunning: compareRunning,
            compareIndex: compareIndex,
            compareTotal: compareTotal,
            priceFailed: priceFailed,
            submittingLabel: label
        )
    }

    /// 支付取消/失败/状态超时后继续支付；复用已有订单并走 againPay。确认下单按钮同样入口。
    private func retryPay() {
        guard paymentTask == nil else { return }
        guard case .selectingSku(let session, _, _, _, _, _, _, _) = state,
              session.createdOrder != nil
        else { return }
        launchPayment(action: "washer-retry-pay") { [weak self] in
            guard let self else { return }
            try await self.retry(session: session)
        }
    }

    private func launchPayment(
        action: String = "washer-payment",
        block: @escaping @MainActor () async throws -> Void
    ) {
        paymentTask = Task { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: action) {
                    OperationTrace.subEvent(self.logger, action, nil, "\(action) start")
                    var aborted = false
                    do {
                        try await block()
                    } catch is PaymentAbort {
                        // 失败结果已由 fail() 记录。
                        aborted = true
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        OperationTrace.failure(self.logger, error, "washer payment crashed")
                        throw error
                    }
                    if !aborted {
                        switch self.state {
                        case .running, .completed:
                            OperationTrace.outcome(self.logger, "success", "washer payment completed")
                        default:
                            OperationTrace.outcome(self.logger, "unknown", "washer payment ended without running state")
                        }
                    }
                }
            } catch {
                // OperationTrace 已记录失败或取消。
            }
            self.paymentTask = nil
            // 支付链结束（成功进运行态或失败回选程序态）后按当前状态决定是否重启后台测价。
            self.launchPriceJob()
        }
    }

    private func pay(session: PenguinLifeWasherSession) async throws {
        // 冻结后台比价/测价：取消剩余候选，读取已确认的当前最优（有价则零测算请求）。
        if let task = priceTask {
            task.cancel()
            await task.value
        }
        priceTask = nil
        priceGeneration += 1
        publishPrice(session, priced: nil, loading: true)
        let priced: PenguinLifeWasherSession
        do {
            priced = try await ensurePriced(session)
        } catch let failure as PricingFailure {
            try abort(session, failure.userMessage, error: failure)
        }
        let withOrder = try await createOrder(priced)
        try await prepayAndPay(withOrder)
    }

    // MARK: - 后台测价

    /// 后台测价：补缺失式填充 token/preview/渠道，仅更新按钮展示。
    /// 截取模式且尚无保留账号时串行比价多个候选；失败静默（按钮回本地估算），
    /// 确认下单会在支付任务内重试并透出原因。
    private func launchPriceJob() {
        guard case .selectingSku(let session, let errorMessage, _, _, _, _, _, _) = state else { return }
        let canPrice =
            session.createdOrder == nil
            && session.selectedSku != nil
            && session.payMethod == nil
            && paymentTask == nil
        guard canPrice else { return }
        // 启动即置转圈：测价期间按钮可见加载态。
        publishPrice(session, priced: nil, loading: true)
        // 失败后的重试沿用单候选补价；仅无报错的首次进入/选择变更执行后台比价。
        let search =
            errorMessage == nil
            && payTokenProvider.isInterceptionEnabled()
            && session.payToken == nil
        let action = search ? "washer-price-search" : "washer-price-refresh"
        launchPriceOperation { [weak self] in
            guard let self else { return }
            do {
                try await OperationTrace.run(logger: self.logger, action: action) {
                    OperationTrace.subEvent(self.logger, action, nil, "\(action) start")
                    if search {
                        await self.searchBestPrice(base: session)
                        return
                    }
                    do {
                        let priced = try await self.ensurePriced(session)
                        self.publishPrice(session, priced: priced, loading: false)
                        OperationTrace.outcome(self.logger, "success", "washer price refresh ready")
                    } catch let failure as PricingFailure {
                        self.publishPrice(session, priced: nil, loading: false)
                        OperationTrace.failure(self.logger, failure, "washer price refresh failed")
                    }
                }
            } catch {
                // 取消：不写回状态。
            }
        }
    }

    private struct AutoPreview {
        let session: PenguinLifeWasherSession
        let preview: PenguinLifeWasherPreview
    }

    private struct AutoCandidate {
        let session: PenguinLifeWasherSession
        let preview: PenguinLifeWasherPreview
        let provisionalPrice: Decimal
    }

    private struct ConfirmedCandidate {
        let session: PenguinLifeWasherSession
        let price: Decimal
    }

    /// 串行比价：会话源解析一次，逐个领取账号；auto 预估、仅新最优跑 manual 确认。
    ///
    /// 并发领取会命中重复账号，必须串行；固定执行 `compareAccountCount` 个候选，
    /// 单个候选失败只跳过。manual 净价是展示与下单的唯一价格来源。
    private func searchBestPrice(base: PenguinLifeWasherSession) async {
        let sourceResult = await payTokenProvider.prepareTokenSource(
            goodsId: base.goodsId,
            imei: base.imei.isEmpty ? nil : base.imei,
            orgId: base.device.orgId,
            deviceName: base.deviceName
        )
        let source: WasherPayTokenSource
        switch sourceResult {
        case .failure(let error):
            OperationTrace.failure(logger, error, "washer price search source failed")
            publishComparison(
                base: base,
                index: Self.compareAccountCount,
                best: nil,
                running: false,
                failed: true
            )
            return
        case .success(let value):
            source = value
        }
        var best: PenguinLifeWasherSession?
        var bestPrice: Decimal?
        for index in 1...Self.compareAccountCount {
            if Task.isCancelled { return }
            let candidate = await tryAutoCandidate(source: source, base: base)
            guard let candidate else {
                publishComparison(
                    base: base,
                    index: index,
                    best: best,
                    running: index < Self.compareAccountCount,
                    failed: index == Self.compareAccountCount && best == nil
                )
                logPriceCandidate(index: index, success: false)
                continue
            }
            if bestPrice == nil || candidate.provisionalPrice < bestPrice! {
                let confirmed = await tryConfirmedCandidate(candidate)
                if let confirmed, bestPrice == nil || confirmed.price < bestPrice! {
                    best = confirmed.session
                    bestPrice = confirmed.price
                }
            }
            publishComparison(
                base: base,
                index: index,
                best: best,
                running: index < Self.compareAccountCount,
                failed: index == Self.compareAccountCount && best == nil
            )
            logPriceCandidate(index: index, success: true)
        }
        await finishComparison(base: base, best: best)
    }

    private func logPriceCandidate(index: Int, success: Bool) {
        OperationTrace.subEvent(
            logger,
            "washer-price-candidate",
            success ? "success" : "failure",
            "washer price candidate index=\(index) total=\(Self.compareAccountCount)"
        )
    }

    /// 比价收尾：无最优标记失败；有最优先恢复就绪态，再后台补支付渠道。
    private func finishComparison(base: PenguinLifeWasherSession, best: PenguinLifeWasherSession?) async {
        guard let best else {
            publishComparison(
                base: base,
                index: Self.compareAccountCount,
                best: nil,
                running: false,
                failed: true
            )
            OperationTrace.failure(logger, nil, "washer price search found no candidate")
            return
        }
        // 比价已结束：先恢复就绪态，再后台补支付渠道（失败留给确认路径重试）。
        publishComparison(base: base, index: Self.compareAccountCount, best: best, running: false)
        var withPayMethod = best
        do {
            withPayMethod = try await ensurePayMethod(best)
        } catch let failure as PricingFailure {
            OperationTrace.failure(logger, failure, "比价完成后获取支付渠道失败")
        } catch {
            return
        }
        publishComparison(base: base, index: Self.compareAccountCount, best: withPayMethod, running: false)
        OperationTrace.outcome(logger, "success", "washer price search completed")
    }

    /// 单个候选：领取 token、网关 auto 测价并算预估净价；失败只跳过该候选。
    private func tryAutoCandidate(source: WasherPayTokenSource, base: PenguinLifeWasherSession) async -> AutoCandidate? {
        guard let token = await acquireCandidateToken(source: source) else { return nil }
        guard let auto = await tryAutoPreview(base: base, token: token) else { return nil }
        guard let provisional = washerProvisionalNetPrice(preview: auto.preview) else { return nil }
        return AutoCandidate(session: auto.session, preview: auto.preview, provisionalPrice: provisional)
    }

    /// 从会话源领取一个候选 token；失败仅记录并返回 nil。
    private func acquireCandidateToken(source: WasherPayTokenSource) async -> String? {
        let result = await source.acquireToken()
        switch result {
        case .success(let token):
            return token
        case .failure(let error):
            OperationTrace.failure(logger, error, "比价候选领取会话失败")
            return nil
        }
    }

    /// 候选 auto 测价（含登录态被拒重领）；失败仅记录并返回 nil。
    private func tryAutoPreview(base: PenguinLifeWasherSession, token: String) async -> AutoPreview? {
        var candidate = base
        candidate.payToken = token
        candidate.preview = nil
        candidate.payMethod = nil
        do {
            let (session, preview) = try await autoPreviewWithReissue(candidate)
            return AutoPreview(session: session, preview: preview)
        } catch let failure as PricingFailure {
            OperationTrace.failure(logger, failure, "比价候选测价失败")
            return nil
        } catch {
            return nil
        }
    }

    /// 新最优候选跑 manual 确认，返回与下单一致的净价；失败返回 nil。
    private func tryConfirmedCandidate(_ candidate: AutoCandidate) async -> ConfirmedCandidate? {
        let preview: PenguinLifeWasherPreview
        do {
            preview = try await reselectIfInterception(session: candidate.session, autoPreview: candidate.preview)
        } catch let failure as PricingFailure {
            OperationTrace.failure(logger, failure, "比价候选确认失败")
            return nil
        } catch {
            return nil
        }
        guard let realPrice = preview.realPrice, let price = Decimal(string: realPrice) else {
            OperationTrace.failure(logger, nil, "比价确认价格缺失: \(preview.realPrice ?? "null")")
            return nil
        }
        var session = candidate.session
        session.preview = preview
        return ConfirmedCandidate(session: session, price: price)
    }

    /// 比价进度与当前最优：选择未变且未进入支付时才写回。
    private func publishComparison(
        base: PenguinLifeWasherSession,
        index: Int,
        best: PenguinLifeWasherSession?,
        running: Bool = true,
        failed: Bool = false
    ) {
        guard !Task.isCancelled else { return }
        guard case .selectingSku(let current, let errorMessage, _, _, _, _, _, let submittingLabel) = state,
              current.sameSelection(as: base),
              paymentTask == nil
        else { return }
        state = .selectingSku(
            session: best ?? current,
            errorMessage: errorMessage,
            priceLoading: false,
            compareRunning: running,
            compareIndex: index,
            compareTotal: Self.compareAccountCount,
            priceFailed: failed && best == nil,
            submittingLabel: submittingLabel
        )
    }

    /// 页面销毁时取消后台比价/测价；已发起的支付任务保持不变。
    func cancelPriceJob() {
        cancelPriceTask()
        guard case .selectingSku(let session, let errorMessage, _, true, _, _, _, let submittingLabel) = state else {
            return
        }
        OperationTrace.event(
            logger: logger,
            action: "washer-price-cancel",
            category: "process",
            outcome: nil,
            message: "washer price comparison cancelled"
        )
        state = .selectingSku(
            session: session,
            errorMessage: errorMessage,
            priceLoading: false,
            compareRunning: false,
            compareIndex: 0,
            compareTotal: 0,
            priceFailed: false,
            submittingLabel: submittingLabel
        )
    }

    private func cancelPriceTask() {
        priceTask?.cancel()
        priceTask = nil
        priceGeneration += 1
    }

    private func launchPriceOperation(_ operation: @escaping @MainActor () async -> Void) {
        priceTask?.cancel()
        priceGeneration += 1
        let generation = priceGeneration
        priceTask = Task { [weak self] in
            await operation()
            guard let self else { return }
            if self.priceGeneration == generation {
                self.priceTask = nil
            }
        }
    }

    /// 仅当状态仍指向测价启动时的同一 session（选择未变）才写回，过期结果丢弃。
    private func publishPrice(_ captured: PenguinLifeWasherSession, priced: PenguinLifeWasherSession?, loading: Bool) {
        guard !Task.isCancelled else { return }
        guard case .selectingSku(let current, let errorMessage, _, _, _, _, _, let submittingLabel) = state,
              current == captured
        else { return }
        state = .selectingSku(
            session: priced ?? current,
            errorMessage: errorMessage,
            priceLoading: loading,
            compareRunning: false,
            compareIndex: 0,
            compareTotal: 0,
            priceFailed: false,
            submittingLabel: submittingLabel
        )
    }

    // MARK: - 测价步骤

    /// 补缺失式测价：token 缺才领、preview 缺才测、渠道/支付方式缺才解析。
    /// 价格任务与确认下单共用；失败抛 `PricingFailure`，消息为可直接展示的用户文案。
    private func ensurePriced(_ session: PenguinLifeWasherSession) async throws -> PenguinLifeWasherSession {
        let withToken = try await ensureToken(session)
        let withPreview = try await ensurePreview(withToken)
        return try await ensurePayMethod(withPreview)
    }

    /// 会话模式与开关一致（token 有无 == 开关态）时按补缺失返回；不一致整组作废——
    /// 页面停留期间切换开关后，token=账号=价格必须贯穿（确认一次点击自愈，换模式重取）。
    private func ensureToken(_ session: PenguinLifeWasherSession) async throws -> PenguinLifeWasherSession {
        let enabled = payTokenProvider.isInterceptionEnabled()
        var base = session
        if (session.payToken != nil) != enabled {
            base.payToken = nil
            base.preview = nil
            base.payMethod = nil
            base.createdOrder = nil
            base.washerOrder = nil
        }
        if base.payToken != nil || !enabled {
            return base
        }
        let prepared = await payTokenProvider.prepareTokenSource(
            goodsId: base.goodsId,
            imei: base.imei.isEmpty ? nil : base.imei,
            orgId: base.device.orgId,
            deviceName: base.deviceName
        )
        let source: WasherPayTokenSource
        switch prepared {
        case .success(let value):
            source = value
        case .failure(let error):
            throw PricingFailure(userMessage: pricingFailureMessage(error))
        }
        switch await source.acquireToken() {
        case .success(let token):
            base.payToken = token
            return base
        case .failure(let error):
            throw PricingFailure(userMessage: pricingFailureMessage(error))
        }
    }

    /// preview 缺失时测算：自动选优 +（截取模式）显式重选，实付与最优净价一致。
    /// 截取会话登录态被拒（token 过期）时作废 token 重领一次后重测。
    private func ensurePreview(_ session: PenguinLifeWasherSession) async throws -> PenguinLifeWasherSession {
        if session.preview != nil {
            return session
        }
        let (effective, autoPreview) = try await autoPreviewWithReissue(session)
        let preview = try await reselectIfInterception(session: effective, autoPreview: autoPreview)
        var updated = effective
        updated.preview = preview
        return updated
    }

    /// 首测；截取会话登录态被拒时作废 token 重领一次后重测，失败统一转 PricingFailure。
    private func autoPreviewWithReissue(
        _ session: PenguinLifeWasherSession
    ) async throws -> (PenguinLifeWasherSession, PenguinLifeWasherPreview) {
        do {
            return (session, try await previewOnce(session: session, payToken: session.payToken))
        } catch {
            if Task.isCancelled { throw CancellationError() }
            if let failure = error as? PricingFailure { throw failure }
            if session.payToken == nil || !isNotLoggedIn(error) {
                throw PricingFailure(
                    userMessage: pricingStepMessage(error, PenguinLifeWasherSessionCopy.previewFailed)
                )
            }
            return try await reissueAndPreview(session)
        }
    }

    /// 重领截取会话并重测；失败统一转 PricingFailure（原始错误穿透上层捕获会卡死状态机）。
    private func reissueAndPreview(
        _ session: PenguinLifeWasherSession
    ) async throws -> (PenguinLifeWasherSession, PenguinLifeWasherPreview) {
        var cleared = session
        cleared.payToken = nil
        let reissued = try await ensureToken(cleared)
        do {
            let preview = try await previewOnce(session: reissued, payToken: reissued.payToken)
            return (reissued, preview)
        } catch {
            if Task.isCancelled { throw CancellationError() }
            throw PricingFailure(
                userMessage: pricingStepMessage(error, PenguinLifeWasherSessionCopy.previewFailed)
            )
        }
    }

    /// 截取模式二次测算：显式选中优惠项（券 + 积分）；原生模式自动选优即净价。
    private func reselectIfInterception(
        session: PenguinLifeWasherSession,
        autoPreview: PenguinLifeWasherPreview
    ) async throws -> PenguinLifeWasherPreview {
        guard let payToken = session.payToken else { return autoPreview }
        do {
            return try await orderRepository.preview(
                itemsJson: buildWasherItemsJson(session: session),
                promotionsJson: buildWasherReselectedPromotionsJson(promotionsJson: autoPreview.promotionsJson),
                isAutoSelectPromotion: Self.promotionSelectionManual,
                forbiddenPromotionsJson: buildWasherForbiddenPromotions(orgId: session.device.orgId),
                payToken: payToken
            )
        } catch {
            if Task.isCancelled { throw CancellationError() }
            throw PricingFailure(
                userMessage: pricingStepMessage(error, PenguinLifeWasherSessionCopy.previewFailed)
            )
        }
    }

    /// 单次 preview 请求（自动选优）；原始错误向外传播（重领判定按错误类型）。
    private func previewOnce(
        session: PenguinLifeWasherSession,
        payToken: String?
    ) async throws -> PenguinLifeWasherPreview {
        try await orderRepository.preview(
            itemsJson: buildWasherItemsJson(session: session),
            promotionsJson: "[]",
            isAutoSelectPromotion: "1",
            forbiddenPromotionsJson: buildWasherForbiddenPromotions(orgId: session.device.orgId),
            payToken: payToken
        )
    }

    /// 渠道与支付方式缺失时解析并缓存；渠道查询遇截取会话登录态被拒时作废 token 重领一次后重解析。
    private func ensurePayMethod(_ session: PenguinLifeWasherSession) async throws -> PenguinLifeWasherSession {
        if session.payMethod != nil {
            return session
        }
        do {
            var updated = session
            updated.payMethod = try await resolvePayMethod(session)
            return updated
        } catch let failure as PricingFailure {
            // 仅截取会话登录态被拒时作废 token 重领；价格缺失、无渠道等业务失败直接透出。
            guard session.payToken != nil, failure.isAuthFailure else { throw failure }
            // 价格与 token 无关（preview 保留），仅作废 token 重领后重查渠道。
            var cleared = session
            cleared.payToken = nil
            let reissued = try await ensureToken(cleared)
            var withPreview = reissued
            withPreview.preview = session.preview
            withPreview.payMethod = try await resolvePayMethod(withPreview)
            return withPreview
        }
    }

    /// 渠道解析：0 元单优先余额，其余优先支付宝。
    private func resolvePayMethod(_ session: PenguinLifeWasherSession) async throws -> PenguinLifeWasherPayMethod {
        guard let payPrice = session.payPrice else {
            throw PricingFailure(userMessage: PenguinLifeWasherSessionCopy.priceMissing)
        }
        let channels = try await fetchUsableChannels(payPrice: payPrice, session: session)
        guard let method = resolveWasherPayMethod(payPrice: payPrice, channels: channels) else {
            throw PricingFailure(userMessage: PenguinLifeWasherSessionCopy.noAlipay)
        }
        return method
    }

    /// 按测算净价取可用支付渠道（余额/支付宝）。
    private func fetchUsableChannels(
        payPrice: String,
        session: PenguinLifeWasherSession
    ) async throws -> [PenguinLifeWasherPayChannel] {
        do {
            return try await orderRepository.fetchPayChannels(
                imei: session.imei,
                goodsId: session.goodsId,
                payPrice: payPrice,
                orgId: session.device.orgId ?? "",
                combineOrderStatus: session.preview?.tradeType == Self.combinedTradeType,
                payToken: session.payToken
            )
        } catch {
            if Task.isCancelled { throw CancellationError() }
            throw PricingFailure(
                userMessage: pricingStepMessage(error, PenguinLifeWasherSessionCopy.payFailed),
                isAuthFailure: isNotLoggedIn(error)
            )
        }
    }

    // MARK: - 建单与支付执行

    private func createOrder(_ session: PenguinLifeWasherSession) async throws -> PenguinLifeWasherSession {
        state = .checkingDevice(session: session)
        try await checkHealth(session)
        state = .checkingLocation(session: session)
        let needsLocation = try await orAbort(
            session: session,
            fallback: PenguinLifeWasherSessionCopy.locationCheckFailed
        ) {
            try await orderRepository.checkLocation(imei: session.imei, orgId: session.device.orgId ?? "")
        }
        if needsLocation {
            try abort(session, PenguinLifeWasherSessionCopy.locationRequired)
        }
        let location = try await resolveLocation(session)
        state = .creatingOrder(session: session)
        // 截取模式：promotions 为显式选中项 + 排除条目（实付与测算净价一致）；
        // 原生模式：仅排除条目，优惠由服务端自动选优。
        let promotionsJson: String
        if session.payToken != nil {
            promotionsJson = buildWasherCreatePromotionsJson(
                promotionsJson: session.preview?.promotionsJson,
                orgId: session.device.orgId
            )
        } else {
            promotionsJson = buildWasherForbiddenPromotions(orgId: session.device.orgId)
        }
        OperationTrace.subEvent(logger, "washer-create-order", nil, "washer order creating")
        // 建单失败：当轮账号作废（token/测算/渠道全清），重测换新账号。
        var clearedSession = session
        clearedSession.payToken = nil
        clearedSession.preview = nil
        clearedSession.payMethod = nil
        let created = try await orAbort(
            session: clearedSession,
            fallback: PenguinLifeWasherSessionCopy.createFailed
        ) {
            try await orderRepository.createOrder(
                imei: session.imei,
                categoryCode: session.device.categoryCode,
                lat: location.0,
                lng: location.1,
                itemsJson: buildWasherItemsJson(session: session),
                promotionsJson: promotionsJson,
                payToken: session.payToken
            )
        }
        logOrderCreated(created.tradeNo)
        var washerOrder: PenguinLifeWasherOrderSnapshot?
        if let combineNo = created.combineNo {
            var withCreated = session
            withCreated.createdOrder = created
            let detail = try await orAbort(
                session: withCreated,
                fallback: PenguinLifeWasherSessionCopy.combineDetailFailed
            ) {
                try await orderRepository.fetchCombineDetail(combineNo: combineNo, payToken: session.payToken)
            }
            guard let found = detail.washerOrder else {
                try abort(withCreated, PenguinLifeWasherSessionCopy.combineDetailFailed)
            }
            washerOrder = found
        }
        var withOrder = session
        withOrder.createdOrder = created
        withOrder.washerOrder = washerOrder
        // 建单成功即登记运行订单：支付/启动任一环节中断（离场、杀进程），主页卡仍可
        // 按订单号查询该单状态；星火单凭池会话，非星火单用本人会话；未支付单由服务端
        // 自动过期，卡片刷新按终态剔除。
        registerRunningOrder(withOrder)
        return withOrder
    }

    private func logOrderCreated(_ tradeNo: String) {
        OperationTrace.subEvent(logger, "washer-create-order", "success", "washer order created tradeNo=\(tradeNo)")
    }

    private func prepayAndPay(_ session: PenguinLifeWasherSession) async throws {
        let orderNo = session.paymentOrderNo
        guard let payMethod = session.payMethod else {
            try abort(session, PenguinLifeWasherSessionCopy.payFailed)
        }
        if payMethod == .balance {
            state = .payingBalance(session: session)
            OperationTrace.subEvent(logger, "washer-pay-balance", nil, "balance payment started")
            try await orAbort(session: session, fallback: PenguinLifeWasherSessionCopy.payFailed) {
                try await orderRepository.payWithBalance(orderNo: orderNo, payToken: session.payToken)
            }
            OperationTrace.subEvent(logger, "washer-pay-balance", "success", "balance payment completed")
            try await startAndLoad(session)
            return
        }
        let payment = try await orAbort(session: session, fallback: PenguinLifeWasherSessionCopy.prepayFailed) {
            try await orderRepository.prepay(
                orderNo: orderNo,
                payType: payMethod.payType,
                againFlag: "1",
                payToken: session.payToken
            )
        }
        if payment.prepayParam.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            try abort(session, PenguinLifeWasherSessionCopy.prepayFailed)
        }
        state = .paying(session: session, payment: payment)
        try await handlePaymentResult(session: session, payment: payment)
    }

    private func retry(session: PenguinLifeWasherSession) async throws {
        // 会话模式与开关一致性对齐：切换后旧单作废（服务端自动过期），按新模式全新下单。
        let aligned: PenguinLifeWasherSession
        do {
            aligned = try await ensureToken(session)
        } catch let failure as PricingFailure {
            try abort(session, failure.userMessage, error: failure)
        }
        if aligned.createdOrder == nil {
            try await pay(session: aligned)
            return
        }
        state = .checkingDevice(session: aligned)
        guard let (effective, channels) = try await retryChannels(aligned: aligned) else { return }
        guard let payMethod = resolveWasherPayMethod(payPrice: effective.payPrice, channels: channels) else {
            try abort(effective, PenguinLifeWasherSessionCopy.noAlipay)
        }
        var payable = effective
        payable.payMethod = payMethod
        try await checkHealth(payable)
        try await prepayAndPay(payable)
    }

    /// 续付渠道查询；截取会话登录态被拒（token 过期）时作废 token 重领一次后重查。
    /// 重领后按新 token 复查已支付（旧 token 下状态不可信）：已支付直接启动并返回 nil。
    private func retryChannels(
        aligned: PenguinLifeWasherSession
    ) async throws -> (PenguinLifeWasherSession, [PenguinLifeWasherPayChannel])? {
        let orderNo = aligned.paymentOrderNo
        var effectiveToken = aligned.payToken
        let channels: [PenguinLifeWasherPayChannel]
        do {
            channels = try await orderRepository.fetchAgainPayChannels(
                orderNo: orderNo,
                shopId: aligned.device.shopId ?? "",
                payToken: aligned.payToken
            )
        } catch {
            if Task.isCancelled { throw CancellationError() }
            if aligned.payToken == nil || !isNotLoggedIn(error) {
                let message = penguinLifeBusinessMessageOrNull(error) ?? PenguinLifeWasherSessionCopy.payFailed
                try abort(aligned, message, error: error)
            }
            var cleared = aligned
            cleared.payToken = nil
            let reissued: PenguinLifeWasherSession
            do {
                reissued = try await ensureToken(cleared)
            } catch let failure as PricingFailure {
                // 重领失败转 abort 语义：PricingFailure 逃逸会卡死状态机。
                try abort(aligned, failure.userMessage, error: failure)
            }
            effectiveToken = reissued.payToken
            channels = try await orAbort(session: aligned, fallback: PenguinLifeWasherSessionCopy.payFailed) {
                try await orderRepository.fetchAgainPayChannels(
                    orderNo: orderNo,
                    shopId: aligned.device.shopId ?? "",
                    payToken: effectiveToken
                )
            }
        }
        // 订单已支付（确认超时/启动失败后的续付；token 重领后旧状态查询不可信）：直接启动防重复扣款。
        if try await resumeIfRepaid(orderNo: orderNo, session: aligned, effectiveToken: effectiveToken) {
            return nil
        }
        var updated = aligned
        updated.payToken = effectiveToken
        return (updated, channels)
    }

    /// 续付前按当前 token 复查支付状态；已支付直接启动设备并返回 true。
    private func resumeIfRepaid(
        orderNo: String,
        session: PenguinLifeWasherSession,
        effectiveToken: String?
    ) async throws -> Bool {
        guard let method = session.payMethod else { return false }
        let repaid = (try? await orderRepository.payStatus(
            orderNo: orderNo,
            payType: method.payType,
            payToken: effectiveToken
        )) == true
        if repaid {
            var updated = session
            updated.payToken = effectiveToken
            try await startAndLoad(updated)
        }
        return repaid
    }

    private func handlePaymentResult(session: PenguinLifeWasherSession, payment: PenguinLifeWasherPrePay) async throws {
        let result = await paymentGateway.pay(orderInfo: payment.prepayParam)
        switch result {
        case .success:
            try await completePayment(session)
        case .cancelled:
            try abort(session, PenguinLifeWasherSessionCopy.payCancelled)
        case .failed(let message):
            try abort(session, message ?? PenguinLifeWasherSessionCopy.payFailed)
        }
    }

    private func completePayment(_ session: PenguinLifeWasherSession) async throws {
        try await pollPaymentStatus(session)
        try await startAndLoad(session)
    }

    private func pollPaymentStatus(_ session: PenguinLifeWasherSession) async throws {
        let orderNo = session.paymentOrderNo
        guard let payType = session.payMethod?.payType else {
            try abort(session, PenguinLifeWasherSessionCopy.payFailed)
        }
        state = .pollingPayStatus(session: session)
        OperationTrace.subEvent(logger, "washer-pay-status", nil, "payment status polling started")
        let paid = try await pollUntilTrue(
            attempts: Self.payStatusAttempts,
            delayMillis: Self.pollDelayMillis
        ) { [logger, orderRepository] in
            do {
                return try await orderRepository.payStatus(
                    orderNo: orderNo,
                    payType: payType,
                    payToken: session.payToken
                )
            } catch {
                OperationTrace.failure(logger, error, "支付状态轮询失败")
                return nil
            }
        }
        if !paid {
            OperationTrace.subEvent(logger, "washer-pay-status", "failure", "payment status polling timed out")
            try abort(session, PenguinLifeWasherSessionCopy.payStatusTimeout)
        }
        OperationTrace.subEvent(logger, "washer-pay-status", "success", "payment status confirmed")
    }

    private func startAndLoad(_ session: PenguinLifeWasherSession) async throws {
        state = .starting(session: session)
        guard let startOrderNo = session.startOrderNo else {
            try abort(session, PenguinLifeWasherSessionCopy.startFailed)
        }
        OperationTrace.subEvent(logger, "washer-start", nil, "device start polling started")
        let started = try await pollUntilTrue(
            attempts: Self.startAttempts,
            delayMillis: Self.pollDelayMillis
        ) { [logger, orderRepository] in
            do {
                return try await orderRepository.deviceIsStart(orderNo: startOrderNo, payToken: session.payToken)
            } catch {
                OperationTrace.failure(logger, error, "设备启动轮询失败")
                return nil
            }
        }
        if !started {
            OperationTrace.subEvent(logger, "washer-start", "failure", "device start polling timed out")
            try abort(session, PenguinLifeWasherSessionCopy.startFailed)
        }
        OperationTrace.subEvent(logger, "washer-start", "success", "device started")
        try await loadDetail(session)
    }

    /// 建单成功即登记运行订单（orderId 为洗衣机子单），供主页卡按订单号查询剩余时间。
    private func registerRunningOrder(_ session: PenguinLifeWasherSession) {
        guard let orderId = session.detailOrderId else { return }
        runningOrderStore.register(
            PenguinLifeWasherRunningOrderEntry(
                orderId: orderId,
                goodsId: session.goodsId,
                payToken: session.payToken,
                createdAt: penguinLifeNowEpochMs()
            )
        )
        OperationTrace.subEvent(
            logger,
            "washer-register-order",
            "success",
            "running order registered orderId=\(orderId)"
        )
    }

    private func checkHealth(_ session: PenguinLifeWasherSession) async throws {
        OperationTrace.subEvent(logger, "washer-health", nil, "device health checking")
        let health = try await orAbort(
            session: session,
            fallback: PenguinLifeWasherSessionCopy.healthFailed
        ) {
            try await orderRepository.checkDevice(goodsId: session.goodsId)
        }
        if !health.health {
            try abort(session, health.faultDesc ?? PenguinLifeWasherSessionCopy.healthFailed)
        }
        guard let msgId = health.msgId, !msgId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            OperationTrace.subEvent(logger, "washer-health", "success", "device health confirmed")
            return
        }
        let synced = try await pollUntilTrue(
            attempts: Self.startAttempts,
            delayMillis: Self.pollDelayMillis
        ) { [logger, orderRepository] in
            do {
                return try await orderRepository.syncMachine(msgId: msgId)
            } catch {
                OperationTrace.failure(logger, error, "设备同步轮询失败")
                return nil
            }
        }
        if !synced {
            OperationTrace.subEvent(logger, "washer-health", "failure", "device sync polling timed out")
            try abort(session, PenguinLifeWasherSessionCopy.healthTimeout)
        }
        OperationTrace.subEvent(logger, "washer-health", "success", "device health confirmed")
    }

    private func loadDetail(_ session: PenguinLifeWasherSession) async throws {
        guard let orderId = session.detailOrderId else { return }
        state = .loadingOrderDetail(session: session)
        do {
            let detail = try await orderRepository.fetchOrderDetail(orderId: orderId, payToken: session.payToken)
            var updated = session
            updated.washerOrder = detail
            let statusText = detail.orderStatus.map { String($0) } ?? "nil"
            OperationTrace.subEvent(logger, "washer-load-detail", "success", "washer detail loaded status=\(statusText)")
            if detail.orderStatus == PenguinLifeWasherOrderStatus.completed {
                state = .completed(session: updated, order: detail)
            } else {
                state = .running(session: updated, order: detail, message: nil)
            }
        } catch {
            if Task.isCancelled { throw CancellationError() }
            let message = penguinLifeBusinessMessageOrNull(error) ?? PenguinLifeWasherSessionCopy.detailFailed
            // 运行态详情加载失败不回选程序页（防误重复下单）：保持 Running + Toast。
            OperationTrace.subEvent(
                logger,
                "washer-load-detail",
                "failure",
                "washer detail load failed: \(OperationTrace.describe(error))"
            )
            state = .running(session: session, order: session.washerOrder, message: message)
        }
    }

    // MARK: - 失败处理与辅助

    /// 失败处理：失败不冻结页面。有设备内容时回选程序表单（反馈经 Toast，已建订单保留，
    /// 再点确认即续付不重复建单）；仅整页无内容（设备加载失败）写 Failed 由页面显示文案。
    private func fail(_ session: PenguinLifeWasherSession?, _ message: String, error: Error? = nil) {
        OperationTrace.failureOrEvent(
            logger: logger,
            error: error,
            action: "washer-flow",
            category: "process",
            message: "washer flow aborted: \(message)"
        )
        if let session {
            state = .selectingSku(session: session, errorMessage: message)
        } else {
            state = .failed(session: nil, message: message)
        }
    }

    private func abort(_ session: PenguinLifeWasherSession?, _ message: String, error: Error? = nil) throws -> Never {
        fail(session, message, error: error)
        throw PaymentAbort()
    }

    private func orAbort<T>(
        session: PenguinLifeWasherSession?,
        fallback: String,
        operation: () async throws -> T
    ) async throws -> T {
        do {
            return try await operation()
        } catch {
            if Task.isCancelled { throw CancellationError() }
            let message = penguinLifeBusinessMessageOrNull(error) ?? fallback
            try abort(session, message, error: error)
        }
    }

    private func resolveLocation(_ session: PenguinLifeWasherSession) async throws -> (String, String) {
        guard let orgIdText = session.device.orgId, let orgId = Int64(orgIdText) else {
            return Self.zeroLocation
        }
        do {
            let outline = try await orderRepository.fetchShopOutline(orgId: orgId, goodsId: session.goodsId)
            guard let lat = outline.lat, let lng = outline.lng else {
                return Self.zeroLocation
            }
            return (String(lat), String(lng))
        } catch let error as CancellationError {
            throw error
        } catch {
            OperationTrace.failure(logger, error, "门店轮廓获取失败，回退零坐标")
            return Self.zeroLocation
        }
    }

    private func pollUntilTrue(
        attempts: Int,
        delayMillis: Int,
        query: () async -> Bool?
    ) async throws -> Bool {
        for _ in 0..<attempts {
            if await query() == true {
                return true
            }
            try await Task.sleep(nanoseconds: UInt64(delayMillis) * 1_000_000)
        }
        return false
    }

    /// 业务失败透传服务端原因；传输/解析失败用当前步骤的语境文案。
    private func pricingStepMessage(_ error: Error, _ fallback: String) -> String {
        penguinLifeBusinessMessageOrNull(error) ?? fallback
    }

    private func pricingFailureMessage(_ error: Error) -> String {
        if let failure = error as? PricingFailure {
            return failure.userMessage
        }
        let text = penguinLifeBusinessMessageOrNull(error) ?? error.localizedDescription
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? PenguinLifeWasherSessionCopy.previewFailed : trimmed
    }

    private func isNotLoggedIn(_ error: Error) -> Bool {
        if let penguinError = error as? PenguinLifeError, case .notLoggedIn = penguinError {
            return true
        }
        return false
    }

    private static let combinedTradeType = 2
    private static let compareAccountCount = 5
    private static let promotionSelectionManual = "0"
    private static let pollDelayMillis = 1_000
    private static let payStatusAttempts = 10
    private static let startAttempts = 24
    private static let zeroLocation = ("0", "0")
}

private extension PenguinLifeWasherSession {
    /// 比价结果只对同一选择有效：商品、SKU 与附加商品一致才写回。
    func sameSelection(as other: PenguinLifeWasherSession) -> Bool {
        goodsId == other.goodsId
            && selectedSkuId == other.selectedSkuId
            && selectedAttachSkuIds == other.selectedAttachSkuIds
    }
}