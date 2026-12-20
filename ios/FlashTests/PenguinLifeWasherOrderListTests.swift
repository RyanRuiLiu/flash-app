import Foundation
import XCTest
@testable import Flash

private enum FakeWasherError: Error {
    case unimplemented
}

private final class FakeWasherCipher: FlashSecretCipher {
    func encrypt(_ plaintext: String) throws -> String {
        plaintext
    }

    func decrypt(_ ciphertext: String) throws -> String {
        ciphertext
    }
}

private final class FakeWasherCardDeviceRepository: PenguinLifeDeviceRepository {
    private let goodsIds: Set<String>

    init(goodsIds: Set<String>) {
        self.goodsIds = goodsIds
    }

    func fetchGoodsDetail(goodsId: String) async throws -> PenguinLifeGoodsDetailSnapshot {
        throw FakeWasherError.unimplemented
    }

    func fetchScanV2(idTypeKey: String, idValue: String) async throws -> PenguinLifeScanV2Result {
        throw FakeWasherError.unimplemented
    }

    func fetchWasherDevice(goodsId: String) async throws -> PenguinLifeWasherDevice {
        guard goodsIds.contains(goodsId) else {
            throw FakeWasherError.unimplemented
        }
        return PenguinLifeWasherDevice(
            goodsId: goodsId,
            name: "洗衣机",
            categoryCode: "00",
            imei: "imei-1",
            orgId: "1",
            shopId: "shop-1",
            machineId: nil,
            payment: nil,
            tradeMain: 1,
            payTypes: [],
            deviceErrorCode: nil,
            deviceErrorMsg: nil,
            announcementContent: nil
        )
    }

    func fetchWasherSkus(goodsId: String) async throws -> [PenguinLifeWasherSku] {
        throw FakeWasherError.unimplemented
    }

    func fetchWasherAttachItems(goodsId: String) async throws -> [PenguinLifeWasherAttachItem] {
        throw FakeWasherError.unimplemented
    }

    func fetchWaterSku(goodsId: String) async throws -> PenguinLifeGoodsSkuSnapshot {
        throw FakeWasherError.unimplemented
    }

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot {
        throw FakeWasherError.unimplemented
    }

    func checkUserIsRisk() async throws -> Bool {
        throw FakeWasherError.unimplemented
    }

    func isCheckLocation(imei: String, orgId: Int64) async throws -> Bool {
        throw FakeWasherError.unimplemented
    }

    func fetchAfterPayChannels(imei: String, orgId: Int64) async throws {
        throw FakeWasherError.unimplemented
    }

    func addAfterPayChannel(method: Int) async throws {
        throw FakeWasherError.unimplemented
    }
}

private final class FakeWasherCardOrderRepository: PenguinLifeWasherOrderRepository {
    var statusOrders: [PenguinLifeWasherOrderListItem] = []
    var detailStatus: Int? = 2
    var detailCompleteTime: String?
    var detailError: Error?
    private(set) var detailOrderIds: [String] = []

    func preview(
        itemsJson: String,
        promotionsJson: String,
        isAutoSelectPromotion: String,
        forbiddenPromotionsJson: String,
        payToken: String?
    ) async throws -> PenguinLifeWasherPreview {
        throw FakeWasherError.unimplemented
    }

    func fetchPayChannels(
        imei: String,
        goodsId: String,
        payPrice: String,
        orgId: String,
        combineOrderStatus: Bool,
        payToken: String?
    ) async throws -> [PenguinLifeWasherPayChannel] {
        throw FakeWasherError.unimplemented
    }

    func fetchAgainPayChannels(
        orderNo: String,
        shopId: String,
        payToken: String?
    ) async throws -> [PenguinLifeWasherPayChannel] {
        throw FakeWasherError.unimplemented
    }

    func checkDevice(goodsId: String) async throws -> PenguinLifeWasherHealth {
        throw FakeWasherError.unimplemented
    }

    func syncMachine(msgId: String) async throws -> Bool {
        throw FakeWasherError.unimplemented
    }

    func checkLocation(imei: String, orgId: String) async throws -> Bool {
        throw FakeWasherError.unimplemented
    }

    func createOrder(
        imei: String,
        categoryCode: String,
        lat: String,
        lng: String,
        itemsJson: String,
        promotionsJson: String,
        payToken: String?
    ) async throws -> PenguinLifeWasherCreatedOrder {
        throw FakeWasherError.unimplemented
    }

    func prepay(
        orderNo: String,
        payType: String,
        againFlag: String,
        payToken: String?
    ) async throws -> PenguinLifeWasherPrePay {
        throw FakeWasherError.unimplemented
    }

    func payWithBalance(orderNo: String, payToken: String?) async throws {
        throw FakeWasherError.unimplemented
    }

    func payStatus(orderNo: String, payType: String, payToken: String?) async throws -> Bool {
        throw FakeWasherError.unimplemented
    }

    func deviceIsStart(orderNo: String, payToken: String?) async throws -> Bool {
        throw FakeWasherError.unimplemented
    }

    func fetchOrderDetail(orderId: String, payToken: String?) async throws -> PenguinLifeWasherOrderSnapshot {
        detailOrderIds.append(orderId)
        if let detailError {
            throw detailError
        }
        return PenguinLifeWasherOrderSnapshot(
            orderNo: orderId,
            orderId: orderId,
            orderType: nil,
            orderStatus: detailStatus,
            completeTime: detailCompleteTime,
            machineFunctionName: nil,
            markMinutes: nil,
            payPrice: nil,
            itemCategories: []
        )
    }

    func fetchWasherStatusOrders(pageSize: String, displayTag: String) async throws -> [PenguinLifeWasherOrderListItem] {
        statusOrders
    }

    func fetchShopOutline(orgId: Int64, goodsId: String) async throws -> PenguinLifeShopOutlineSnapshot {
        throw FakeWasherError.unimplemented
    }

    func fetchCombineDetail(combineNo: String, payToken: String?) async throws -> PenguinLifeWasherCombineDetail {
        throw FakeWasherError.unimplemented
    }

    func fetchFaultSolution(orderNo: String, payToken: String?) async -> String? {
        nil
    }
}

@MainActor
final class PenguinLifeWasherOrderListTests: XCTestCase {
    private let completeTime = "2026-12-20 23:30:00"
    private let goodsId = PenguinLifeWasherDevices.all[0].goodsId

    private func makeListItemJSON(
        idJSON: String = "\"ext-1\"",
        id: String? = nil,
        orderStatus: Int = 2,
        goodsId: String,
        completeTime: String? = nil,
        compleTime: String? = nil
    ) -> String {
        let idValue = id.map { "\"\($0)\"" } ?? idJSON
        let complete = completeTime.map { ",\"completeTime\":\"\($0)\"" } ?? ""
        let itemComplete = compleTime.map { ",\"compleTime\":\"\($0)\"" } ?? ""
        return """
        {"list":[{"id":\(idValue),"orderStatus":\(orderStatus)\(complete),
        "tradeOrderItem":[{"goodsId":"\(goodsId)"\(itemComplete)}]}]}
        """
    }

    private func parseItems(_ json: String) throws -> [PenguinLifeWasherOrderListItem] {
        let data = try PenguinLifeJson.decode(JSONValue.self, from: Data(json.utf8))
        return parseWasherOrderListItems(data)
    }

    func testOrderList_jsonNullIdFallsBackToOrderId() throws {
        let json =
            """
            {"list":[{"id":null,"orderId":"9001","orderStatus":2,
            "tradeOrderItem":[{"goodsId":"\(goodsId)"}]}]}
            """
        let item = try XCTUnwrap(try parseItems(json).first)
        XCTAssertEqual(item.navigationId(), "9001")
    }

    func testOrderList_externalRunningOrderCarriesCompleteTime() throws {
        let item = try XCTUnwrap(
            try parseItems(makeListItemJSON(goodsId: goodsId, completeTime: completeTime)).first
        )
        let running = try XCTUnwrap(item.toWasherRunningOrder())
        XCTAssertEqual(running.orderId, "ext-1")
        XCTAssertNotNil(running.completeTimeEpochMs)
    }

    func testOrderList_externalRunningOrderCarriesNestedCompleteTime() throws {
        let item = try XCTUnwrap(
            try parseItems(makeListItemJSON(goodsId: goodsId, compleTime: completeTime)).first
        )
        let running = try XCTUnwrap(item.toWasherRunningOrder())
        XCTAssertNotNil(running.completeTimeEpochMs)
    }

    func testOrderList_externalRunningOrderOnUnknownDeviceStillMaps() throws {
        let item = try XCTUnwrap(
            try parseItems(makeListItemJSON(goodsId: "9999", completeTime: completeTime)).first
        )
        let running = try XCTUnwrap(item.toWasherRunningOrder())
        XCTAssertEqual(running.goodsId, "9999")
        XCTAssertNotNil(running.completeTimeEpochMs)
    }

    func testCard_externalOrderOnUnknownDeviceShowsEphemeralColumnAndCountdown() async {
        let repository = FakeWasherCardOrderRepository()
        repository.statusOrders = [
            PenguinLifeWasherOrderListItem(
                fields: [
                    "id": "ext-unknown",
                    "orderStatus": "2",
                    "completeTime": completeTime,
                ],
                tradeOrderItems: [["goodsId": "9999"]]
            ),
        ]
        let viewModel = makeViewModel(orderRepository: repository)

        await viewModel.refreshAwait(reason: "test")

        XCTAssertTrue(viewModel.cardState.devices.contains { $0.goodsId == "9999" })
        let running = viewModel.cardState.runningOrders["9999"]
        XCTAssertEqual(running?.orderId, "ext-unknown")
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let state = penguinLifeWasherCardState(
            entry: nil,
            runningOrder: running,
            isLoggedIn: true,
            nowEpochMs: now
        )
        XCTAssertNotEqual(state.valueText, "使用中")
        XCTAssertNotEqual(state.valueText, "—")
    }

    func testOrderList_combinedOrderPrefersWasherCategoryItem() throws {
        // 组合单附加商品项可能排在洗衣机项之前，必须按 goodsCategory=00 选定洗衣机商品与完成时间。
        let json = """
        {"list":[{"id":"id-combined","orderStatus":2,"tradeOrderItem":[
        {"goodsId":"addon-1","goodsCategory":"04","compleTime":"2026-12-20 22:00:00"},
        {"goodsId":"1101169505","goodsCategory":"00","compleTime":"\(completeTime)"}]}]}
        """
        let item = try XCTUnwrap(try parseItems(json).first)
        let running = try XCTUnwrap(item.toWasherRunningOrder())
        XCTAssertEqual(running.goodsId, "1101169505")
        XCTAssertEqual(running.completeTimeEpochMs, penguinLifeWasherParseCompleteTime(completeTime))
    }

    func testOrderList_combinedOrderWithoutCategoryPrefersRegisteredDevice() throws {
        let json = """
        {"list":[{"id":"id-combined-no-category","orderStatus":2,"tradeOrderItem":[
        {"goodsId":"addon-1"},{"goodsId":"1101169505"}]}]}
        """
        let item = try XCTUnwrap(try parseItems(json).first)
        let running = try XCTUnwrap(
            item.toWasherRunningOrder(preferredGoodsIds: ["1101169505"])
        )
        XCTAssertEqual(running.goodsId, "1101169505")
    }

    func testOrderDetail_mapsNestedCompleTimeWhenTopLevelBlank() throws {
        let json = """
        {"id":"id-1","orderNo":"no-1","orderStatus":2,"completeTime":" ",
        "tradeOrderItem":[{"goodsCategory":"00","compleTime":"\(completeTime)"}]}
        """
        let dto = try PenguinLifeJson.decode(PenguinLifeWasherOrderDto.self, from: Data(json.utf8))
        let snapshot = dto.toOrderSnapshot()
        XCTAssertEqual(snapshot.orderId, "id-1")
        XCTAssertEqual(snapshot.orderNo, "no-1")
        XCTAssertEqual(snapshot.completeTime, completeTime)
    }

    func testCard_externalOrderShowsCountdownFromListAndDetail() async {
        let repository = FakeWasherCardOrderRepository()
        repository.statusOrders = [
            PenguinLifeWasherOrderListItem(
                fields: ["id": "ext-1", "orderStatus": "2"],
                tradeOrderItems: [["goodsId": goodsId]]
            ),
        ]
        repository.detailCompleteTime = completeTime
        let viewModel = makeViewModel(orderRepository: repository)

        await viewModel.refreshAwait(reason: "test")

        let running = viewModel.cardState.runningOrders[goodsId]
        XCTAssertEqual(running?.orderId, "ext-1")
        XCTAssertNotNil(running?.completeTimeEpochMs)
    }

    func testCard_externalOrderDetailFailureUsesListCompleteTime() async {
        let repository = FakeWasherCardOrderRepository()
        repository.statusOrders = [
            PenguinLifeWasherOrderListItem(
                fields: ["id": "ext-2", "orderStatus": "2", "completeTime": completeTime],
                tradeOrderItems: [["goodsId": goodsId]]
            ),
        ]
        repository.detailError = FakeWasherError.unimplemented
        let viewModel = makeViewModel(orderRepository: repository)

        await viewModel.refreshAwait(reason: "test")

        XCTAssertNotNil(viewModel.cardState.runningOrders[goodsId]?.completeTimeEpochMs)
    }

    func testCard_registeredPendingOrderKeptUntilTerminal() async {
        let repository = FakeWasherCardOrderRepository()
        repository.detailStatus = 0
        let preferences = makeTestPreferences("WasherCard-\(UUID().uuidString)")
        let cipher = FakeWasherCipher()
        let runningStore = PenguinLifeWasherRunningOrderStore(preferences: preferences, secretCipher: cipher)
        runningStore.register(
            PenguinLifeWasherRunningOrderEntry(
                orderId: "reg-1",
                goodsId: goodsId,
                payToken: nil,
                createdAt: 1
            )
        )
        let viewModel = makeViewModel(
            orderRepository: repository,
            runningOrderStore: runningStore,
            scannedStore: PenguinLifeWasherScannedStore(preferences: preferences, secretCipher: cipher)
        )

        await viewModel.refreshAwait(reason: "pending")
        XCTAssertTrue(runningStore.entries.contains { $0.orderId == "reg-1" })

        repository.detailStatus = 3
        await viewModel.refreshAwait(reason: "terminal")
        XCTAssertFalse(runningStore.entries.contains { $0.orderId == "reg-1" })
    }

    private func makeViewModel(
        orderRepository: FakeWasherCardOrderRepository,
        runningOrderStore: PenguinLifeWasherRunningOrderStore? = nil,
        scannedStore: PenguinLifeWasherScannedStore? = nil
    ) -> PenguinLifeWasherCardViewModel {
        let holder = PenguinLifeSessionHolder()
        holder.markHydrated()
        holder.set(PenguinLifeSession(token: "tk", phone: "138"))
        let preferences = makeTestPreferences("WasherCardDevice-\(UUID().uuidString)")
        let cipher = FakeWasherCipher()
        return PenguinLifeWasherCardViewModel(
            deviceRepository: FakeWasherCardDeviceRepository(goodsIds: [goodsId]),
            orderRepository: orderRepository,
            sessionHolder: holder,
            runningOrderStore: runningOrderStore
                ?? PenguinLifeWasherRunningOrderStore(preferences: preferences, secretCipher: cipher),
            scannedStore: scannedStore
                ?? PenguinLifeWasherScannedStore(preferences: preferences, secretCipher: cipher),
            networkWatcher: NetworkWatcher()
        )
    }
}