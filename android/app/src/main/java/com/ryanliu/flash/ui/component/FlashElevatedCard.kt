package com.ryanliu.flash.ui.component

import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.ryanliu.flash.ui.theme.isFlashDarkBackground

/**
 * 应用统一卡片：ElevatedCard（自带阴影）+ 品牌容器色。
 *
 * 容器色恒比页面底亮一档：浅色=surfaceContainerLowest（白），深色=surfaceContainer；
 * 阴影由 ElevatedCard 默认层级提供。全应用卡片统一经此组件渲染。
 */
@Composable
fun FlashElevatedCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val containerColor =
        if (isFlashDarkBackground()) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
    ElevatedCard(
        modifier = modifier,
        colors = CardDefaults.elevatedCardColors(containerColor = containerColor),
        content = { content() },
    )
}
