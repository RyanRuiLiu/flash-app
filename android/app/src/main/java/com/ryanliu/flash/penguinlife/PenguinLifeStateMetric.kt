package com.ryanliu.flash.penguinlife

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.ryanliu.flash.ui.component.FlashMetricColumn

/** 登录前占位列：单列「状态 / 未登录」。 */
@Composable
fun PenguinLifeStateMetric(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        FlashMetricColumn(
            modifier = Modifier.weight(1f),
            label = "状态",
            value = "未登录",
            isLoading = false,
            valueTextStyle = MaterialTheme.typography.titleMedium,
            valueColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}
