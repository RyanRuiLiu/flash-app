package com.ryanliu.flash.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight

/**
 * 应用排版：Material 3 默认字形之上加重 display / headline / title / label 字重；
 * 黑白灰方案无彩色层级，以字重对比传递视觉层级。
 */
internal val FlashTypography: Typography =
    run {
        val base = Typography()
        Typography(
            displayLarge = base.displayLarge.copy(fontWeight = FontWeight.SemiBold),
            displayMedium = base.displayMedium.copy(fontWeight = FontWeight.SemiBold),
            displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold),
            headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
            headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Medium),
            headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Medium),
            titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Medium),
            bodyLarge = base.bodyLarge,
            bodyMedium = base.bodyMedium,
            bodySmall = base.bodySmall,
            labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium),
            labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium),
            labelSmall = base.labelSmall.copy(fontWeight = FontWeight.Medium),
        )
    }
