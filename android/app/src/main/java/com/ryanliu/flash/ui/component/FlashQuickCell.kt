package com.ryanliu.flash.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.isFlashDarkBackground

private const val DISABLED_CONTAINER_ALPHA = 0.48f

/** 设备格容器色：比卡片高一档（浅 surfaceContainerLow，深 surfaceContainerHigh）。 */
@Composable
public fun flashQuickCellContainerColor(): Color =
    if (isFlashDarkBackground()) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

/**
 * 首页设备格统一瓦片：shape.small 圆角 + 容器色 + 中心纵排内容。
 *
 * `enabled = false` 时容器降透明且不可点击；`overlay` 承载整格扫光等背景层。
 */
@Composable
public fun FlashQuickCell(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    val cellShape = MaterialTheme.shapes.small
    val containerColor = flashQuickCellContainerColor()
    Box(
        modifier =
            modifier
                .clip(cellShape)
                .then(
                    if (enabled && onClick != null) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                ).background(
                    color =
                        if (enabled) {
                            containerColor
                        } else {
                            containerColor.copy(alpha = DISABLED_CONTAINER_ALPHA)
                        },
                    shape = cellShape,
                ).semantics {
                    contentDescription?.let { text -> this.contentDescription = text }
                },
    ) {
        Box(modifier = Modifier.matchParentSize(), content = overlay)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = Tokens.SpacingXSmall),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            content()
        }
    }
}
