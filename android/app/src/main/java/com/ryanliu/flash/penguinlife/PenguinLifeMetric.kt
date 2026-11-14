package com.ryanliu.flash.penguinlife

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import com.ryanliu.flash.ui.component.FlashShimmerBar
import com.ryanliu.flash.ui.theme.Tokens

private const val LINE_HEIGHT_FALLBACK_MULTIPLIER = 1.5f

/** 指标值槽位高度：对齐文字行高，加载与就绪共用以免卡片跳动。 */
@Composable
private fun metricValueSlotHeight(textStyle: TextStyle): Dp =
    with(LocalDensity.current) {
        if (textStyle.lineHeight.isSpecified) {
            textStyle.lineHeight.toDp()
        } else {
            textStyle.fontSize.toDp() * LINE_HEIGHT_FALLBACK_MULTIPLIER
        }
    }

/**
 * 指标值单元：加载显示扫光短条，就绪显示文本；缺失显示 —。
 */
@Composable
internal fun PenguinLifeMetricValue(
    modifier: Modifier = Modifier,
    value: String?,
    isLoading: Boolean,
    valueTextStyle: TextStyle,
    valueColor: Color,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(metricValueSlotHeight(valueTextStyle)),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            FlashShimmerBar()
        } else {
            Text(
                text = value ?: "—",
                style = valueTextStyle,
                color = valueColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 指标列：label 在上、value 在下，整体居中。 */
@Composable
internal fun PenguinLifeMetricColumn(
    modifier: Modifier = Modifier,
    label: String,
    value: String?,
    isLoading: Boolean,
    valueTextStyle: TextStyle,
    valueColor: Color,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        PenguinLifeMetricValue(
            modifier = Modifier.padding(top = Tokens.SpacingTiny),
            value = value,
            isLoading = isLoading,
            valueTextStyle = valueTextStyle,
            valueColor = valueColor,
        )
    }
}

/** 未登录占位：状态 / 未登录 单列指标行。 */
@Composable
internal fun PenguinLifeStateMetric(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        PenguinLifeMetricColumn(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(horizontal = Tokens.MetricColumnHorizontalPadding),
            label = "状态",
            value = "未登录",
            isLoading = false,
            valueTextStyle = MaterialTheme.typography.titleMedium,
            valueColor = MaterialTheme.colorScheme.onSurface,
        )
    }
}
