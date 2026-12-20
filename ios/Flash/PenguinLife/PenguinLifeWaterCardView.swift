import SwiftUI

/// 首页喝水记录卡片：设备筛选 + 今日 / 昨日 / 近 7 天；点击卡片循环筛选。
struct PenguinLifeWaterCardView: View {
    @ObservedObject var viewModel: PenguinLifeWaterCardViewModel
    @ScaledMetric(relativeTo: .footnote) private var firstColumnWidth: CGFloat = 44

    var body: some View {
        FlashElevatedCard {
            Button {
                viewModel.cycleFilter()
            } label: {
                waterStatsGrid
                    .padding(FlashTokens.spacingLarge)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("轻点切换统计设备")
        }
    }

    private var waterStatsGrid: some View {
        let uiState = viewModel.uiState
        // 未登录或未完成首刷：数值槽恒为「—」，不做特殊占位（卡片高度稳定）。
        let showValueLoading = uiState.isLoggedIn && (uiState.isLoading || !uiState.hasCompletedRefresh)
        let stats = uiState.stats
        return VStack(alignment: .leading, spacing: 0) {
            headerRow(filterLabel: uiState.filterLabel)
            dataRow(period: "今日", stats: stats?.today, showValueLoading: showValueLoading, emphasized: true)
                .padding(.top, FlashTokens.spacingXSmall)
            dataRow(period: "昨日", stats: stats?.yesterday, showValueLoading: showValueLoading, emphasized: false)
                .padding(.top, FlashTokens.spacingTiny)
            dataRow(period: "近 7 天", stats: stats?.last7Days, showValueLoading: showValueLoading, emphasized: false)
                .padding(.top, FlashTokens.spacingTiny)
        }
        .frame(maxWidth: .infinity)
    }

    private func headerRow(filterLabel: String) -> some View {
        HStack(spacing: 0) {
            Text(filterLabel)
                .font(FlashTypography.labelMedium)
                .foregroundStyle(FlashColors.accent)
                .lineLimit(1)
                .truncationMode(.tail)
                .frame(width: firstColumnWidth, alignment: .leading)
            ForEach(Self.metricHeaders, id: \.self) { label in
                Text(label)
                    .font(FlashTypography.labelMedium)
                    .foregroundStyle(FlashColors.secondaryLabel)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, FlashTokens.metricColumnHorizontalPadding)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func dataRow(
        period: String,
        stats: PenguinLifeWaterDayStats?,
        showValueLoading: Bool,
        emphasized: Bool
    ) -> some View {
        HStack(spacing: 0) {
            Text(period)
                .font(FlashTypography.labelMedium)
                .foregroundStyle(FlashColors.secondaryLabel)
                .lineLimit(1)
                .truncationMode(.tail)
                .frame(width: firstColumnWidth, alignment: .leading)
            waterGridValue(
                value: stats.map { String($0.orderCount) },
                showValueLoading: showValueLoading,
                emphasized: emphasized
            )
            waterGridValue(
                value: stats.map { formatWaterVolumeLiter($0.volumeMl) },
                showValueLoading: showValueLoading,
                emphasized: emphasized
            )
            waterGridValue(
                value: stats.map { formatWaterAmountYuan($0.amountYuan) },
                showValueLoading: showValueLoading,
                emphasized: emphasized
            )
        }
        .frame(maxWidth: .infinity)
    }

    private func waterGridValue(
        value: String?,
        showValueLoading: Bool,
        emphasized: Bool
    ) -> some View {
        FlashMetricColumn(
            label: nil,
            value: value,
            isLoading: showValueLoading,
            valueFont: emphasized ? FlashTypography.titleSmall : FlashTypography.bodyMedium,
            valueColor: emphasized ? FlashColors.label : FlashColors.secondaryLabel
        )
        .frame(maxWidth: .infinity)
    }

    private static let metricHeaders = ["次数", "水量", "金额"]
}