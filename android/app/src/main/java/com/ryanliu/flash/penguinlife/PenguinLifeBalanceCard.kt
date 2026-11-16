package com.ryanliu.flash.penguinlife

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.penguinlife.data.formatTokenCoinFen
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashMetricColumn
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens

/**
 * 首页账户余额卡片：余额 / 小票 / 积分。
 */
@Composable
fun PenguinLifeBalanceCard(
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeBalanceCardViewModel = hiltViewModel(),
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
            if (uiState.refreshFailed && uiState.balance == null) {
                PenguinLifeStateMetric(
                    value = "加载失败，点击重试",
                    valueColor = MaterialTheme.colorScheme.error,
                    onClick = viewModel::refreshOnEntry,
                )
                return@Column
            }
            BalanceMetrics(uiState = uiState)
        }
    }
}

@Composable
private fun BalanceMetrics(uiState: PenguinLifeBalanceCardUiState) {
    val showValueLoading = uiState.isLoading || !uiState.hasCompletedRefresh
    val balance = uiState.balance
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        FlashMetricColumn(
            modifier = Modifier.weight(1f),
            label = "余额",
            value = balance?.balanceYuan,
            isLoading = showValueLoading,
        )
        FlashMetricColumn(
            modifier = Modifier.weight(1f),
            label = "小票",
            value = balance?.tokenCoinFen?.let(::formatTokenCoinFen),
            isLoading = showValueLoading,
        )
        FlashMetricColumn(
            modifier = Modifier.weight(1f),
            label = "积分",
            value = balance?.integral?.toString(),
            isLoading = showValueLoading,
        )
    }
}
