package com.ryanliu.flash.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 全局 Switch 配色：未选中白滑块，轨道/边框随深浅档容器色。 */
@Composable
public fun flashSwitchColors(): SwitchColors {
    val isDarkBackground = isFlashDarkBackground()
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
