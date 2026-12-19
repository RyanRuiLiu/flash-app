import XCTest
@testable import Flash

private enum FakeDispenseError: Error {
    case unimplemented
}

private final class FakeDispenseDeviceRepository: PenguinLifeDeviceRepository {
    var goodsDetail: PenguinLifeGoodsDetailSnapshot?
    var waterSku: PenguinLifeGoodsSkuSnapshot?
    var outline = PenguinLifeShopOutlineSnapshot(lat: 32.0, lng: 120.0)
    var risk = false
    var checkLocation = false
    var afterPayChannelsError: Error?
    var addChannelError: Error?
    private(set) var addChannelMethods: [Int] = []
    private(set) var checkUserIsRiskCalls = 0
    private(set) var fetchAfterPayChannelsCalls = 0
    private(set) var isCheckLocationCalls = 0

    func fetchGoodsDetail(goodsId: String) async throws -> PenguinLifeGoodsDetailSnapshot {
        guard let goodsDetail else { throw FakeDispenseError.unimplemented }
        return goodsDetail
    }

    func fetchScanV2(idTypeKey: String, idValue: String) async throws -> PenguinLifeScanV2Result {
        throw FakeDispenseError.unimplemented
    }

    func fetchWasherDevice(goodsId: String) async throws -> PenguinLifeWasherDevice {
        throw FakeDispenseError.unimplemented
    }

    func fetchWasherSkus(goodsId: String) async throws -> [PenguinLifeWasherSku] {
        throw FakeDispenseError.unimplemented
    }

    func fetchWasherAttachItems(goodsId: String) async throws -> [PenguinLifeWasherAttachItem] {
        throw FakeDispenseError.unimplemented
    }

    func fetchWaterSku(goodsId: String) async throws -> PenguinLifeGoodsSkuSnapshot {
        guard let waterSku else { throw FakeDispenseError.unimplemented }
        return waterSku
    }

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot {
        outline
    }

    func checkUserIsRisk() async throws -> Bool {
        checkUserIsRiskCalls += 1
        return risk
    }

    func isCheckLocation(imei: String, orgId: Int64) async throws -> Bool {
        isCheckLocationCalls += 1
        return checkLocation
    }

    func fetchAfterPayChannels(imei: String, orgId: Int64) async throws {
        fetchAfterPayChannelsCalls += 1
        if let afterPayChannelsError { throw afterPayChannelsError }
    }

    func addAfterPayChannel(method: Int) async throws {
        addChannelMethods.append(method)
        if let addChannelError { throw addChannelError }
    }
}

private final class FakeDispenseWaterSyncRepository: PenguinLifeWaterSyncRepository {
    var preSyncResults: [Result<PenguinLifeWaterSyncSnapshot, Error>] = []
    var unlockResult: Result<PenguinLifeWaterUnlockSnapshot, Error> = .failure(FakeDispenseError.unimplemented)
    var msgSyncResults: [Result<PenguinLifeWaterMsgSyncSnapshot?, Error>] = []
    var waterSyncResults: [Result<PenguinLifeWaterSyncSnapshot?, Error>] = []
    var endWaterResult: Result<Void, Error> = .success(())
    var creatingResults: [Result<PenguinLifeAfterPayCreatingSnapshot, Error>] = []
    var orderSyncResults: [Result<PenguinLifeOrderSyncSnapshot?, Error>] = []
    var ackResult = true
    private(set) var unlockRequests: [PenguinLifeWaterUnlockRequest] = []
    private(set) var endWaterGoodsIds: [String] = []
    private(set) var creatingOrderNos: [String] = []
    private(set) var orderSyncOrderNos: [String] = []
    private(set) var ackMsgIds: [String] = []
    private(set) var waterSyncSkuIds: [String] = []

    func preSyncWater(skuId: String) async throws -> PenguinLifeWaterSyncSnapshot {
        guard !preSyncResults.isEmpty else { throw FakeDispenseError.unimplemented }
        return try preSyncResults.removeFirst().get()
    }

    func unlock(request: PenguinLifeWaterUnlockRequest) async throws -> PenguinLifeWaterUnlockSnapshot {
        unlockRequests.append(request)
        return try unlockResult.get()
    }

    func msgSync(msgId: String) async throws -> PenguinLifeWaterMsgSyncSnapshot? {
        guard !msgSyncResults.isEmpty else { throw FakeDispenseError.unimplemented }
        return try msgSyncResults.removeFirst().get()
    }

    func waterSync(skuId: String) async throws -> PenguinLifeWaterSyncSnapshot? {
        waterSyncSkuIds.append(skuId)
        guard !waterSyncResults.isEmpty else { throw FakeDispenseError.unimplemented }
        return try waterSyncResults.removeFirst().get()
    }

    func endWater(goodsId: String) async throws {
        endWaterGoodsIds.append(goodsId)
        try endWaterResult.get()
    }

    func createAfterPay(orderNo: String) async throws -> PenguinLifeAfterPayCreatingSnapshot {
        creatingOrderNos.append(orderNo)
        guard !creatingResults.isEmpty else { throw FakeDispenseError.unimplemented }
        return try creatingResults.removeFirst().get()
    }

    func orderSync(orderNo: String, payType: String) async throws -> PenguinLifeOrderSyncSnapshot? {
        orderSyncOrderNos.append(orderNo)
        guard !orderSyncResults.isEmpty else { throw FakeDispenseError.unimplemented }
        return try orderSyncResults.removeFirst().get()
    }

    func awaitMsgSyncAck(msgId: String) async -> Bool {
        ackMsgIds.append(msgId)
        return ackResult
    }
}

@MainActor
final class PenguinLifeDispenseControllerTests: XCTestCase {
    private let device = PenguinLifeDevice(goodsId: "1100953319", name: "28-2右")

    private func detail(
        deviceErrorCode: String? = nil,
        deviceErrorMsg: String? = nil
    ) -> PenguinLifeGoodsDetailSnapshot {
        PenguinLifeGoodsDetailSnapshot(
            goodsId: device.goodsId,
            name: "28-2右",
            imei: "imei-1",
            orgId: "100",
            shopId: "shop-1",
            deviceErrorCode: deviceErrorCode,
            deviceErrorMsg: deviceErrorMsg,
            categoryCode: "04",
            payment: "after",
            supportAppUserFinish: true,
            flowmeter: 1
        )
    }

    private func makeRepositories() -> (FakeDispenseDeviceRepository, FakeDispenseWaterSyncRepository) {
        let deviceRepository = FakeDispenseDeviceRepository()
        deviceRepository.goodsDetail = detail()
        deviceRepository.waterSku = PenguinLifeGoodsSkuSnapshot(
            goodsId: device.goodsId,
            skuId: "sku-1",
            name: "饮水",
            billingRate: "0.05"
        )
        let syncRepository = FakeDispenseWaterSyncRepository()
        syncRepository.preSyncResults = [.success(snapshot(workStatus: 1))]
        syncRepository.unlockResult = .success(PenguinLifeWaterUnlockSnapshot(msgId: "m-1", orderNo: "o-1"))
        syncRepository.ackResult = true
        return (deviceRepository, syncRepository)
    }

    private func snapshot(
        status: Int? = nil,
        workStatus: Int? = nil,
        amount: String? = nil,
        identify: String? = nil
    ) -> PenguinLifeWaterSyncSnapshot {
        PenguinLifeWaterSyncSnapshot(status: status, workStatus: workStatus, amount: amount, identify: identify)
    }

    private func paidCreating(orderNo: String = "order-9") -> PenguinLifeAfterPayCreatingSnapshot {
        PenguinLifeAfterPayCreatingSnapshot(orderId: "id-1", orderNo: orderNo, orderStatus: 2, payType: "15")
    }

    private func waitUntil(
        timeout: TimeInterval = 4,
        _ condition: @escaping @MainActor () -> Bool
    ) async {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if condition() { return }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("condition not met within \(timeout)s")
    }

    func testFreshStartThenStopSettlesAndReturnsIdle() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.waterSyncResults = [
            .success(snapshot(status: 4)),
            .success(snapshot(status: 3, amount: "0.05", identify: "order-9")),
        ]
        syncRepository.creatingResults = [.success(paidCreating())]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        await waitUntil { controller.phases[self.device.goodsId] == .running }

        XCTAssertEqual(deviceRepository.addChannelMethods, [15])
        XCTAssertEqual(deviceRepository.checkUserIsRiskCalls, 0)
        XCTAssertEqual(deviceRepository.isCheckLocationCalls, 1)
        XCTAssertEqual(syncRepository.unlockRequests.count, 1)
        let request = syncRepository.unlockRequests[0]
        XCTAssertEqual(request.skuId, "sku-1")
        XCTAssertEqual(request.imei, "imei-1")
        XCTAssertEqual(request.lat, 32.0)
        XCTAssertEqual(request.lng, 120.0)
        XCTAssertEqual(request.promotionsJson, buildWaterUnlockPromotionsJson(usePointsInPromotions: false))
        XCTAssertEqual(syncRepository.ackMsgIds, ["m-1"])

        controller.stop(goodsId: device.goodsId)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }

        XCTAssertEqual(syncRepository.endWaterGoodsIds, [device.goodsId])
        XCTAssertEqual(syncRepository.creatingOrderNos, ["order-9"])
        XCTAssertEqual(syncRepository.orderSyncOrderNos, [])
    }

    func testBlockedAdmissionShowsTipAndReturnsIdleWithoutUnlock() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        deviceRepository.goodsDetail = detail(deviceErrorCode: "4204", deviceErrorMsg: "服务端原文")
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        XCTAssertEqual(controller.phases[device.goodsId], .starting)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertTrue(syncRepository.unlockRequests.isEmpty)
        XCTAssertTrue(deviceRepository.addChannelMethods.isEmpty)
        XCTAssertTrue(syncRepository.waterSyncSkuIds.isEmpty)
    }

    func testSoftInUseFreshBlockedAfterPreSync() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        deviceRepository.goodsDetail = detail(deviceErrorCode: "2")
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertTrue(syncRepository.unlockRequests.isEmpty)
    }

    func testPreSyncBusyBlocksAdmission() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.preSyncResults = [.success(snapshot(workStatus: 3))]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertTrue(syncRepository.unlockRequests.isEmpty)
        XCTAssertTrue(deviceRepository.addChannelMethods.isEmpty)
    }

    func testResumeAdmissionSkipsUnlockAndQuietPrep() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.preSyncResults = [.success(snapshot(workStatus: 2))]
        syncRepository.waterSyncResults = [
            .success(snapshot(status: 4)),
            .success(snapshot(status: 3, amount: "0", identify: nil)),
        ]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: true)
        await waitUntil { controller.phases[self.device.goodsId] == .running }
        XCTAssertTrue(syncRepository.unlockRequests.isEmpty)
        XCTAssertEqual(deviceRepository.fetchAfterPayChannelsCalls, 0)
        XCTAssertTrue(deviceRepository.addChannelMethods.isEmpty)

        controller.stop(goodsId: device.goodsId)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertEqual(syncRepository.endWaterGoodsIds, [device.goodsId])
        XCTAssertTrue(syncRepository.creatingOrderNos.isEmpty)
    }

    func testPointsRiskFallbackDisablesPointsPromotion() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        deviceRepository.risk = true
        syncRepository.waterSyncResults = [
            .success(snapshot(status: 4)),
            .success(snapshot(status: 3, amount: "0", identify: nil)),
        ]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: true)
        await waitUntil { controller.phases[self.device.goodsId] == .running }
        XCTAssertEqual(deviceRepository.checkUserIsRiskCalls, 1)
        XCTAssertEqual(
            syncRepository.unlockRequests.first?.promotionsJson,
            buildWaterUnlockPromotionsJson(usePointsInPromotions: false)
        )
        controller.stop(goodsId: device.goodsId)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
    }

    func testPointsAllowedEnablesPointsPromotion() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.waterSyncResults = [
            .success(snapshot(status: 4)),
            .success(snapshot(status: 3, amount: "0", identify: nil)),
        ]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: true)
        await waitUntil { controller.phases[self.device.goodsId] == .running }
        XCTAssertEqual(deviceRepository.checkUserIsRiskCalls, 1)
        XCTAssertEqual(
            syncRepository.unlockRequests.first?.promotionsJson,
            buildWaterUnlockPromotionsJson(usePointsInPromotions: true)
        )
        controller.stop(goodsId: device.goodsId)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
    }

    func testAfterPayChannelsFailureFailsBeforeUnlock() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        deviceRepository.afterPayChannelsError = PenguinLifeError.network("boom")
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: true)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertTrue(syncRepository.unlockRequests.isEmpty)
        XCTAssertEqual(deviceRepository.checkUserIsRiskCalls, 0)
        XCTAssertTrue(deviceRepository.addChannelMethods.isEmpty)
    }

    func testAckTimeoutFailsAndReturnsIdle() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.ackResult = false
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertTrue(syncRepository.waterSyncSkuIds.isEmpty)
    }

    func testSettlementUsesCreatingOrderNoAndPollsOrderSync() async throws {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.waterSyncResults = [.success(snapshot(status: 3, amount: "0.05", identify: "o-1"))]
        syncRepository.creatingResults = [
            .success(PenguinLifeAfterPayCreatingSnapshot(
                orderId: "id-1",
                orderNo: "order-9-new",
                orderStatus: 0,
                payType: "15"
            )),
        ]
        syncRepository.orderSyncResults = [
            .success(PenguinLifeOrderSyncSnapshot(code: "1", messageId: "")),
            .success(PenguinLifeOrderSyncSnapshot(code: "0", messageId: "msg-1")),
        ]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        await waitUntil(timeout: 6) { controller.phases[self.device.goodsId] == .idle }
        XCTAssertEqual(syncRepository.creatingOrderNos, ["o-1"])
        XCTAssertEqual(syncRepository.orderSyncOrderNos, ["order-9-new", "order-9-new"])
        XCTAssertTrue(syncRepository.endWaterGoodsIds.isEmpty)
    }

    func testDeviceFaultReturnsIdle() async {
        let (deviceRepository, syncRepository) = makeRepositories()
        syncRepository.waterSyncResults = [.success(snapshot(status: 6))]
        let controller = PenguinLifeDispenseController(
            deviceRepository: deviceRepository,
            waterSyncRepository: syncRepository
        )
        controller.start(device: device, usePointsDiscount: false)
        await waitUntil { controller.phases[self.device.goodsId] == .idle }
        XCTAssertEqual(syncRepository.waterSyncSkuIds, ["sku-1"])
    }
}