package com.ryanliu.flash.penguinlife

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterDayStats
import com.ryanliu.flash.penguinlife.data.formatWaterAmountYuan
import com.ryanliu.flash.penguinlife.data.formatWaterVolumeLiter
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashMetricColumn
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens

private const val CYCLE_FILTER_CLICK_LABEL = "切换统计设备"

/** 首列固定宽：容纳最长时段/筛选标签，切换筛选时列位不动。 */
private const val FIRST_COLUMN_WIDTH_DP = 44
private val firstColumnWidth = FIRST_COLUMN_WIDTH_DP.dp

/**
 * 首页喝水记录卡片：设备筛选 + 今日 / 昨日 / 近 7 天；点击卡片循环筛选。
 */
@Composable
fun PenguinLifeWaterCard(
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeWaterCardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FlashToastEffect(messages = viewModel.messages)

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(Tokens.SpacingLarge)) {
            if (!uiState.isLoggedIn) {
                PenguinLifeStateMetric()
                return@Column
            }
            // 刷新失败且有上次数据：保留旧值（失败经 Toast 提示，网络恢复自动刷新）。
            if (uiState.refreshFailed && uiState.stats == null) {
                PenguinLifeStateMetric(
                    value = "加载失败，点击重试",
                    valueColor = MaterialTheme.colorScheme.error,
                    onClick = viewModel::refreshOnEntry,
                )
                return@Column
            }
            WaterStatsGrid(
                uiState = uiState,
                modifier =
                    Modifier.clickable(
                        onClickLabel = CYCLE_FILTER_CLICK_LABEL,
                        onClick = viewModel::cycleFilter,
                    ),
            )
        }
    }
}

@Composable
private fun WaterStatsGrid(
    uiState: PenguinLifeWaterCardUiState,
    modifier: Modifier = Modifier,
) {
    val showValueLoading = uiState.isLoading || !uiState.hasCompletedRefresh
    val stats = uiState.stats
    Column(modifier = modifier.fillMaxWidth()) {
        WaterGridHeaderRow(filterLabel = uiState.filterLabel)
        WaterGridDataRow(
            period = "今日",
            stats = stats?.today,
            showValueLoading = showValueLoading,
            emphasized = true,
            modifier = Modifier.padding(top = Tokens.SpacingXSmall),
        )
        WaterGridDataRow(
            period = "昨日",
            stats = stats?.yesterday,
            showValueLoading = showValueLoading,
            emphasized = false,
            modifier = Modifier.padding(top = Tokens.SpacingTiny),
        )
        WaterGridDataRow(
            period = "近 7 天",
            stats = stats?.last7Days,
            showValueLoading = showValueLoading,
            emphasized = false,
            modifier = Modifier.padding(top = Tokens.SpacingTiny),
        )
    }
}

@Composable
private fun WaterGridHeaderRow(
    filterLabel: String,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = filterLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(firstColumnWidth),
        )
        listOf("次数", "水量", "金额").forEach { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = Tokens.MetricColumnHorizontalPadding),
            )
        }
    }
}

@Composable
private fun WaterGridDataRow(
    period: String,
    stats: PenguinLifeWaterDayStats?,
    showValueLoading: Boolean,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = period,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(firstColumnWidth),
        )
        WaterGridValue(
            modifier = Modifier.weight(1f),
            value = stats?.orderCount?.toString(),
            showValueLoading = showValueLoading,
            emphasized = emphasized,
        )
        WaterGridValue(
            modifier = Modifier.weight(1f),
            value = stats?.let { formatWaterVolumeLiter(it.volumeMl) },
            showValueLoading = showValueLoading,
            emphasized = emphasized,
        )
        WaterGridValue(
            modifier = Modifier.weight(1f),
            value = stats?.let { formatWaterAmountYuan(it.amountYuan) },
            showValueLoading = showValueLoading,
            emphasized = emphasized,
        )
    }
}

@Composable
private fun WaterGridValue(
    modifier: Modifier,
    value: String?,
    showValueLoading: Boolean,
    emphasized: Boolean,
) {
    FlashMetricColumn(
        modifier = modifier,
        label = null,
        value = value,
        isLoading = showValueLoading,
        valueTextStyle =
            if (emphasized) {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
            } else {
                MaterialTheme.typography.bodyMedium
            },
        valueColor =
            if (emphasized) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
    )
}
