package com.ryanliu.flash.penguinlife

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

private const val DARK_BACKGROUND_LUMINANCE_THRESHOLD = 0.5f

/** 全局 Switch 配色：未选中白滑块，轨道/边框随深浅档容器色。 */
@Composable
internal fun flashSwitchColors(): SwitchColors {
    val isDarkBackground =
        MaterialTheme.colorScheme.background.luminance() < DARK_BACKGROUND_LUMINANCE_THRESHOLD
    val uncheckedTrackColor =
        if (isDarkBackground) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    return SwitchDefaults.colors(
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = uncheckedTrackColor,
        uncheckedBorderColor = uncheckedTrackColor,
    )
}
