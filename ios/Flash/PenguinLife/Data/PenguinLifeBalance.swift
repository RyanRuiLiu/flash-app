import Foundation

/// 账户余额快照：余额为元字符串原样，小票为分，积分为整数。
struct PenguinLifeBalanceSnapshot: Equatable {
    let balanceYuan: String?
    let tokenCoinFen: Int64?
    let integral: Int64?
}

private let fenPerYuan: Int64 = 100

/// 小票分 → 元文本（保留两位小数）。
func formatTokenCoinFen(_ fen: Int64) -> String {
    let absolute = abs(fen)
    let fraction = String(format: "%02d", absolute % fenPerYuan)
    let body = "\(absolute / fenPerYuan).\(fraction)"
    return fen < 0 ? "-\(body)" : body
}

/// 账户余额查询契约（user/balance）。
protocol PenguinLifeBalanceRepository {
    func fetchBalance() async throws -> PenguinLifeBalanceSnapshot
}

/// 账户余额查询实现（user/balance）。
final class PenguinLifeBalanceRepositoryImpl: PenguinLifeBalanceRepository {
    private let remote: PenguinLifeRemoteDataSource

    init(remote: PenguinLifeRemoteDataSource) {
        self.remote = remote
    }

    func fetchBalance() async throws -> PenguinLifeBalanceSnapshot {
        let envelope = try await remote.userBalance(fields: [:]).get()
        try envelope.requireSuccess()
        guard case .object(let fields)? = envelope.data else {
            throw PenguinLifeError.business(code: envelope.code, message: envelope.msg ?? "")
        }
        let balance = fields["balance"]?.primitiveContent
        let tokenCoin = fields["tokenCoin"]?.primitiveContent
        let integral = fields["integral"]?.primitiveContent
        return PenguinLifeBalanceSnapshot(
            balanceYuan: balance?.trimmedNonBlank == nil ? nil : balance,
            tokenCoinFen: tokenCoin.flatMap { Int64($0) },
            integral: integral.flatMap { Int64($0) }
        )
    }
}