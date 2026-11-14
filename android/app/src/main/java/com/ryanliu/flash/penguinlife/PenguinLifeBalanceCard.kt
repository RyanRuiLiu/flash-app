package com.ryanliu.flash.penguinlife

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.ryanliu.flash.penguinlife.data.formatTokenCoinFen
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.theme.Tokens

/**
 * 首页账户余额卡片：余额 / 小票 / 积分 三列指标。
 */
@Composable
fun PenguinLifeBalanceCard(
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeBalanceCardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(uiState.isLoggedIn) {
        viewModel.refreshOnEntry()
    }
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
            BalanceMetrics(uiState = uiState)
        }
    }
}

@Composable
private fun BalanceMetrics(uiState: PenguinLifeBalanceCardUiState) {
    val showValueLoading = uiState.isLoading || !uiState.hasCompletedRefresh
    val balance = uiState.balance.takeUnless { uiState.refreshFailed }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        BalanceMetric(
            modifier = Modifier.weight(1f),
            label = "余额",
            value = balance?.balanceYuan,
            isLoading = showValueLoading,
        )
        BalanceMetric(
            modifier = Modifier.weight(1f),
            label = "小票",
            value = balance?.tokenCoinFen?.let(::formatTokenCoinFen),
            isLoading = showValueLoading,
        )
        BalanceMetric(
            modifier = Modifier.weight(1f),
            label = "积分",
            value = balance?.integral?.toString(),
            isLoading = showValueLoading,
        )
    }
}

@Composable
private fun BalanceMetric(
    modifier: Modifier,
    label: String,
    value: String?,
    isLoading: Boolean,
) {
    PenguinLifeMetricColumn(
        modifier = modifier.padding(horizontal = Tokens.MetricColumnHorizontalPadding),
        label = label,
        value = value,
        isLoading = isLoading,
        valueTextStyle = MaterialTheme.typography.titleMedium,
        valueColor = MaterialTheme.colorScheme.onSurface,
    )
}
