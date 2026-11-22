package com.ryanliu.flash.ui.component

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.isFlashDarkBackground

/**
 * 应用统一卡片：ElevatedCard（自带阴影）+ 品牌容器色。
 *
 * 容器色恒比页面底亮一档：浅色=surfaceContainerLowest（白），深色=surfaceContainer；
 * 阴影由 ElevatedCard 默认层级提供。全应用卡片统一经此组件渲染。
 *
 * [borderColor] 为卡片边缘边框颜色（绘制于容器色之上，形状与卡片一致）；透明色
 * 即无边框观感。供需要状态标识的卡片使用（如浴室卡延长服务），颜色可由调用方
 * 做补间动画。
 */
@Composable
fun FlashElevatedCard(
    modifier: Modifier = Modifier,
    borderColor: Color = Color.Transparent,
    content: @Composable () -> Unit,
) {
    val containerColor =
        if (isFlashDarkBackground()) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
    // 显式取卡片默认形状：内层边框 Box 需与卡片圆角完全一致，边框才贴合卡片边缘。
    val shape = CardDefaults.elevatedShape
    ElevatedCard(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.elevatedCardColors(containerColor = containerColor),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .border(Tokens.HoldBorderWidth, borderColor, shape),
        ) {
            content()
        }
    }
}
