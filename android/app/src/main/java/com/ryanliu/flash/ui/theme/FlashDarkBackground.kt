package com.ryanliu.flash.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.luminance

private const val DARK_BACKGROUND_LUMINANCE_THRESHOLD = 0.5f

/** 页面底色是否为深色档：按背景亮度判定，供容器色分层与功能色选择复用。 */
@Composable
internal fun isFlashDarkBackground(): Boolean =
    MaterialTheme.colorScheme.background.luminance() < DARK_BACKGROUND_LUMINANCE_THRESHOLD
