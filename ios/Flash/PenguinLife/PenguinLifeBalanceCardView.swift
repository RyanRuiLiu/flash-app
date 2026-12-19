import SwiftUI

/// 首页账户余额卡片：余额 / 小票 / 积分。
struct PenguinLifeBalanceCardView: View {
    @ObservedObject var viewModel: PenguinLifeBalanceCardViewModel

    var body: some View {
        FlashElevatedCard {
            balanceMetrics
                .padding(FlashTokens.spacingLarge)
        }
    }

    private var balanceMetrics: some View {
        let uiState = viewModel.uiState
        // 未登录或未完成首刷：数值槽恒为「—」，不做特殊占位（卡片高度稳定）。
        let showValueLoading = uiState.isLoggedIn && (uiState.isLoading || !uiState.hasCompletedRefresh)
        let balance = uiState.balance
        return HStack(alignment: .top, spacing: 0) {
            FlashMetricColumn(
                label: "余额",
                value: balance?.balanceYuan,
                isLoading: showValueLoading
            )
            .frame(maxWidth: .infinity)
            FlashMetricColumn(
                label: "小票",
                value: balance?.tokenCoinFen.map(formatTokenCoinFen),
                isLoading: showValueLoading
            )
            .frame(maxWidth: .infinity)
            FlashMetricColumn(
                label: "积分",
                value: balance?.integral.map { String($0) },
                isLoading: showValueLoading
            )
            .frame(maxWidth: .infinity)
        }
    }
}