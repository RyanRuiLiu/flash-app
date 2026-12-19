import XCTest
@testable import Flash

final class PenguinLifeBalanceRepositoryTests: XCTestCase {
    override func setUp() {
        super.setUp()
        StubURLProtocol.reset()
    }

    override func tearDown() {
        StubURLProtocol.reset()
        super.tearDown()
    }

    func testFetchBalanceParsesThreeFields() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"data":{"balance":"12.34","tokenCoin":1234,"integral":56},"t":1}
        """)
        let repository = PenguinLifeBalanceRepositoryImpl(remote: makeStubPenguinLifeRemote())
        let snapshot = try await repository.fetchBalance()
        XCTAssertEqual(
            snapshot,
            PenguinLifeBalanceSnapshot(balanceYuan: "12.34", tokenCoinFen: 1234, integral: 56)
        )
        XCTAssertEqual(StubURLProtocol.requestCount, 1)
        XCTAssertEqual(StubURLProtocol.requests.first?.url?.path, "/user/balance")
    }

    func testFetchBalanceMissingFieldsMapToNil() async throws {
        StubURLProtocol.enqueue("""
        {"code":0,"msg":"成功","data":{},"t":1}
        """)
        let repository = PenguinLifeBalanceRepositoryImpl(remote: makeStubPenguinLifeRemote())
        let snapshot = try await repository.fetchBalance()
        XCTAssertNil(snapshot.balanceYuan)
        XCTAssertNil(snapshot.tokenCoinFen)
        XCTAssertNil(snapshot.integral)
    }

    func testFetchBalanceBusinessErrorFails() async {
        StubURLProtocol.enqueue("""
        {"code":2,"msg":"请登录"}
        """)
        let repository = PenguinLifeBalanceRepositoryImpl(remote: makeStubPenguinLifeRemote())
        do {
            _ = try await repository.fetchBalance()
            XCTFail("expected failure")
        } catch let error as PenguinLifeError {
            XCTAssertEqual(error.messageText, "请登录")
        } catch {
            XCTFail("unexpected error: \(error)")
        }
    }
}