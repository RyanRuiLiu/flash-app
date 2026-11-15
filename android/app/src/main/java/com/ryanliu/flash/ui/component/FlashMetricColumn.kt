package com.ryanliu.flash.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import com.ryanliu.flash.ui.theme.Tokens

private const val LINE_HEIGHT_FALLBACK_MULTIPLIER = 1.5f

/** 加载与就绪共用槽位高度，避免卡片跳动。 */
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
 * 指标列：label 在上、value 在下的等宽列。
 *
 * 加载态为扫光条、槽位高度一致防跳动；[label] 传 null 为纯值列（统计网格数据行）；
 * [onClick] 非 null 时整列可点（ripple + 读屏 Button 角色），点击区域含水平内边距。
 */
@Composable
fun FlashMetricColumn(
    label: String?,
    value: String?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    valueTextStyle: TextStyle = MaterialTheme.typography.titleMedium,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val root =
        modifier
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(),
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ).padding(horizontal = Tokens.MetricColumnHorizontalPadding)
    Column(modifier = root, horizontalAlignment = Alignment.CenterHorizontally) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (label != null) {
                            Modifier.padding(top = Tokens.SpacingTiny)
                        } else {
                            Modifier
                        },
                    ).height(metricValueSlotHeight(valueTextStyle)),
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
}
