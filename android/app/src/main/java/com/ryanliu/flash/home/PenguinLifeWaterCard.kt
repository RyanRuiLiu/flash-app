package com.ryanliu.flash.home

import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ryanliu.flash.penguinlife.PenguinLifeWaterCardViewModel
import com.ryanliu.flash.penguinlife.data.PenguinLifeWaterDayStats
import com.ryanliu.flash.penguinlife.data.formatTokenCoinYuan
import com.ryanliu.flash.penguinlife.data.formatWaterAmountYuan
import com.ryanliu.flash.penguinlife.data.formatWaterVolumeLiter
import com.ryanliu.flash.ui.theme.Tokens

/** 首列宽度：容纳时段名与小票值。 */
private val PeriodColumnWidth: Dp = 88.dp

/**
 * 首页饮水统计卡片：今日 / 昨日 / 近 7 天 + 小票余额（表头首格）。
 */
@Composable
fun PenguinLifeWaterCard(
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeWaterCardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()

    LaunchedEffect(uiState.isLoggedIn) {
        viewModel.refreshOnEntry()
    }
    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors =
            androidx.compose.material3.CardDefaults.cardColors(
                // 卡片容器比页面底亮一档：浅色=白（surfaceContainerLowest），深色=surfaceContainer（对齐参考公式）
                containerColor =
                    if (darkTheme) {
                        MaterialTheme.colorScheme.surfaceContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLowest
                    },
            ),
    ) {
        Column(modifier = Modifier.padding(Tokens.SpacingLarge)) {
            if (!uiState.isLoggedIn) {
                Text(
                    text = "状态：未登录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            WaterCardHeader(uiState.tokenCoinFen, uiState.isLoading)
            StatRow(
                period = "今日",
                stats = uiState.stats?.today,
                isLoading = uiState.isLoading,
                refreshFailed = uiState.refreshFailed,
                emphasized = true,
            )
            StatRow(
                period = "昨日",
                stats = uiState.stats?.yesterday,
                isLoading = uiState.isLoading,
                refreshFailed = uiState.refreshFailed,
                emphasized = false,
            )
            StatRow(
                period = "近7天",
                stats = uiState.stats?.last7Days,
                isLoading = uiState.isLoading,
                refreshFailed = uiState.refreshFailed,
                emphasized = false,
            )
        }
    }
}

@Composable
private fun WaterCardHeader(
    tokenCoinFen: Long?,
    isLoading: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "小票:${if (isLoading) "—" else tokenCoinFen?.let(::formatTokenCoinYuan) ?: "—"}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(PeriodColumnWidth),
        )
        MetricHeaderLabel(modifier = Modifier.weight(1f), label = "次数")
        MetricHeaderLabel(modifier = Modifier.weight(1f), label = "水量")
        MetricHeaderLabel(modifier = Modifier.weight(1f), label = "金额")
    }
}

@Composable
private fun MetricHeaderLabel(
    modifier: Modifier,
    label: String,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun StatRow(
    period: String,
    stats: PenguinLifeWaterDayStats?,
    isLoading: Boolean,
    refreshFailed: Boolean,
    emphasized: Boolean,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = Tokens.SpacingXSmall),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = period,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(PeriodColumnWidth),
        )
        StatValue(
            modifier = Modifier.weight(1f),
            isLoading = isLoading,
            text = stats?.orderCount?.toString(),
            failed = refreshFailed,
            emphasized = emphasized,
        )
        StatValue(
            modifier = Modifier.weight(1f),
            isLoading = isLoading,
            text = stats?.let { formatWaterVolumeLiter(it.volumeMl) },
            failed = refreshFailed,
            emphasized = emphasized,
        )
        StatValue(
            modifier = Modifier.weight(1f),
            isLoading = isLoading,
            text = stats?.let { formatWaterAmountYuan(it.amountYuan) },
            failed = refreshFailed,
            emphasized = emphasized,
        )
    }
}

@Composable
private fun StatValue(
    modifier: Modifier,
    isLoading: Boolean,
    text: String?,
    failed: Boolean,
    emphasized: Boolean,
) {
    when {
        isLoading -> {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }

        failed || text == null -> {
            DashText(modifier = modifier)
        }

        else -> {
            ValueText(modifier = modifier, text = text, emphasized = emphasized)
        }
    }
}

@Composable
private fun DashText(modifier: Modifier) {
    Text(
        text = "—",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun ValueText(
    modifier: Modifier,
    text: String,
    emphasized: Boolean,
) {
    Text(
        text = text,
        style =
            if (emphasized) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.bodyMedium
            },
        color =
            if (emphasized) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        modifier = modifier,
    )
}
