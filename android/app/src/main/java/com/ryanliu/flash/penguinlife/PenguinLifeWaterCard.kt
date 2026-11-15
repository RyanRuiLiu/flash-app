package com.ryanliu.flash.penguinlife

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterDayStats
import com.ryanliu.flash.penguinlife.data.formatWaterAmountYuan
import com.ryanliu.flash.penguinlife.data.formatWaterVolumeLiter
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.theme.Tokens

private const val CYCLE_FILTER_CLICK_LABEL = "切换统计设备"

/**
 * 首页喝水记录卡片：设备筛选 + 今日 / 昨日 / 近 7 天；点击卡片循环筛选。
 */
@Composable
fun PenguinLifeWaterCard(
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeWaterCardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(Tokens.SpacingLarge)) {
            if (!uiState.isLoggedIn) {
                PenguinLifeStateMetric()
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
    val stats = uiState.stats.takeUnless { uiState.refreshFailed }
    val firstColumnLabels =
        listOf(uiState.filterLabel, "今日", "昨日", "近7天")
    val firstColumnWidth = rememberFirstColumnWidth(firstColumnLabels)
    Column(modifier = modifier.fillMaxWidth()) {
        WaterGridHeaderRow(filterLabel = uiState.filterLabel, firstColumnWidth = firstColumnWidth)
        WaterGridDataRow(
            period = "今日",
            stats = stats?.today,
            showValueLoading = showValueLoading,
            emphasized = true,
            firstColumnWidth = firstColumnWidth,
            modifier = Modifier.padding(top = Tokens.SpacingXSmall),
        )
        WaterGridDataRow(
            period = "昨日",
            stats = stats?.yesterday,
            showValueLoading = showValueLoading,
            emphasized = false,
            firstColumnWidth = firstColumnWidth,
            modifier = Modifier.padding(top = Tokens.SpacingTiny),
        )
        WaterGridDataRow(
            period = "近7天",
            stats = stats?.last7Days,
            showValueLoading = showValueLoading,
            emphasized = false,
            firstColumnWidth = firstColumnWidth,
            modifier = Modifier.padding(top = Tokens.SpacingTiny),
        )
    }
}

/**
 * 首列宽取全部首列标签的实测最大值，随文案与字体缩放自适应；列宽行间共用保证对齐。
 */
@Composable
private fun rememberFirstColumnWidth(labels: List<String>): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = MaterialTheme.typography.labelMedium
    return remember(labels, textStyle, density.fontScale) {
        with(density) {
            labels
                .maxOf { label ->
                    textMeasurer
                        .measure(text = label, style = textStyle, maxLines = 1, softWrap = false)
                        .size.width
                }.toDp()
        } + Tokens.SpacingTiny
    }
}

@Composable
private fun WaterGridHeaderRow(
    filterLabel: String,
    firstColumnWidth: Dp,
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
    firstColumnWidth: Dp,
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
    PenguinLifeMetricValue(
        modifier =
            modifier.padding(horizontal = Tokens.MetricColumnHorizontalPadding),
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
