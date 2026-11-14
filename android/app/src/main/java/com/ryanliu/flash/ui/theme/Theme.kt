package com.ryanliu.flash.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/*
 * Zinc 中性色阶品牌配色：黑白灰为唯一基调，无品牌级强调色。
 * Error 是唯一允许的彩色（功能性警示，Tailwind Red）。
 * 全部对比度符合 WCAG AA。
 */

// ---- Zinc 中性色阶参考 ----
// 50  FAFAFA   100 F4F4F5   200 E4E4E7   300 D4D4D8
// 400 A1A1AA   500 71717A   600 52525B   700 3F3F46
// 800 27272A   900 18181B   950 09090B

// ---- Light ColorScheme ----
private val LightPrimary = Color(0xFF18181B)
private val LightOnPrimary = Color(0xFFFAFAFA)
private val LightPrimaryContainer = Color(0xFF27272A)
private val LightOnPrimaryContainer = Color(0xFFFAFAFA)
private val LightInversePrimary = Color(0xFFA1A1AA)
private val LightSecondary = Color(0xFF27272A)
private val LightOnSecondary = Color(0xFFFAFAFA)
private val LightSecondaryContainer = Color(0xFFE4E4E7)
private val LightOnSecondaryContainer = Color(0xFF18181B)
private val LightTertiary = Color(0xFF3F3F46)
private val LightOnTertiary = Color(0xFFFAFAFA)
private val LightTertiaryContainer = Color(0xFFE4E4E7)
private val LightOnTertiaryContainer = Color(0xFF18181B)
private val LightBackground = Color(0xFFF4F4F5)
private val LightOnBackground = Color(0xFF09090B)
private val LightSurface = Color(0xFFF4F4F5)
private val LightOnSurface = Color(0xFF09090B)
private val LightSurfaceVariant = Color(0xFFE4E4E7)
private val LightOnSurfaceVariant = Color(0xFF27272A)
private val LightSurfaceTint = Color(0xFF18181B)
private val LightInverseSurface = Color(0xFF18181B)
private val LightInverseOnSurface = Color(0xFFE4E4E7)
private val LightError = Color(0xFFDC2626)
private val LightOnError = Color(0xFFFFFFFF)
private val LightErrorContainer = Color(0xFFFEE2E2)
private val LightOnErrorContainer = Color(0xFF7F1D1D)
private val LightOutline = Color(0xFF3F3F46)
private val LightOutlineVariant = Color(0xFFD4D4D8)
private val LightScrim = Color(0xFF000000)
private val LightSurfaceBright = Color(0xFFFAFAFA)
private val LightSurfaceContainer = Color(0xFFE4E4E7)
private val LightSurfaceContainerHigh = Color(0xFFD4D4D8)
private val LightSurfaceContainerHighest = Color(0xFFBABAC1)
private val LightSurfaceContainerLow = Color(0xFFF4F4F5)
private val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
private val LightSurfaceDim = Color(0xFFD4D4D8)
private val LightPrimaryFixed = Color(0xFFE4E4E7)
private val LightPrimaryFixedDim = Color(0xFFD4D4D8)
private val LightOnPrimaryFixed = Color(0xFF18181B)
private val LightOnPrimaryFixedVariant = Color(0xFF27272A)
private val LightSecondaryFixed = Color(0xFFE4E4E7)
private val LightSecondaryFixedDim = Color(0xFFD4D4D8)
private val LightOnSecondaryFixed = Color(0xFF18181B)
private val LightOnSecondaryFixedVariant = Color(0xFF27272A)
private val LightTertiaryFixed = Color(0xFFE4E4E7)
private val LightTertiaryFixedDim = Color(0xFFD4D4D8)
private val LightOnTertiaryFixed = Color(0xFF18181B)
private val LightOnTertiaryFixedVariant = Color(0xFF3F3F46)

// ---- Dark ColorScheme ----
private val DarkPrimary = Color(0xFFFAFAFA)
private val DarkOnPrimary = Color(0xFF18181B)
private val DarkPrimaryContainer = Color(0xFF3F3F46)
private val DarkOnPrimaryContainer = Color(0xFFE4E4E7)
private val DarkInversePrimary = Color(0xFF18181B)
private val DarkSecondary = Color(0xFFD4D4D8)
private val DarkOnSecondary = Color(0xFF18181B)
private val DarkSecondaryContainer = Color(0xFF3F3F46)
private val DarkOnSecondaryContainer = Color(0xFFE4E4E7)
private val DarkTertiary = Color(0xFFD4D4D8)
private val DarkOnTertiary = Color(0xFF18181B)
private val DarkTertiaryContainer = Color(0xFF3F3F46)
private val DarkOnTertiaryContainer = Color(0xFFE4E4E7)
private val DarkBackground = Color(0xFF0F0F11)
private val DarkOnBackground = Color(0xFFE4E4E7)
private val DarkSurface = Color(0xFF0F0F11)
private val DarkOnSurface = Color(0xFFE4E4E7)
private val DarkSurfaceVariant = Color(0xFF3F3F46)
private val DarkOnSurfaceVariant = Color(0xFFD4D4D8)
private val DarkSurfaceTint = Color(0xFFFAFAFA)
private val DarkInverseSurface = Color(0xFFE4E4E7)
private val DarkInverseOnSurface = Color(0xFF18181B)
private val DarkError = Color(0xFFF87171)
private val DarkOnError = Color(0xFF450A0A)
private val DarkErrorContainer = Color(0xFF7F1D1D)
private val DarkOnErrorContainer = Color(0xFFFECACA)
private val DarkOutline = Color(0xFFD4D4D8)
private val DarkOutlineVariant = Color(0xFF52525B)
private val DarkScrim = Color(0xFF000000)
private val DarkSurfaceBright = Color(0xFF3F3F46)
private val DarkSurfaceContainer = Color(0xFF18181B)
private val DarkSurfaceContainerHigh = Color(0xFF27272A)
private val DarkSurfaceContainerHighest = Color(0xFF3F3F46)
private val DarkSurfaceContainerLow = Color(0xFF0F0F11)
private val DarkSurfaceContainerLowest = Color(0xFF050507)
private val DarkSurfaceDim = Color(0xFF09090B)

// Fixed 系列：与 Light 主题完全相同的取值
private val DarkPrimaryFixed = Color(0xFFE4E4E7)
private val DarkPrimaryFixedDim = Color(0xFFD4D4D8)
private val DarkOnPrimaryFixed = Color(0xFF18181B)
private val DarkOnPrimaryFixedVariant = Color(0xFF3F3F46)
private val DarkSecondaryFixed = Color(0xFFE4E4E7)
private val DarkSecondaryFixedDim = Color(0xFFD4D4D8)
private val DarkOnSecondaryFixed = Color(0xFF18181B)
private val DarkOnSecondaryFixedVariant = Color(0xFF52525B)
private val DarkTertiaryFixed = Color(0xFFE4E4E7)
private val DarkTertiaryFixedDim = Color(0xFFD4D4D8)
private val DarkOnTertiaryFixed = Color(0xFF18181B)
private val DarkOnTertiaryFixedVariant = Color(0xFF71717A)

/**
 * 应用主题：Zinc 黑白灰品牌配色（静态，不启用动态颜色），深浅色跟随系统，
 * 并同步状态栏与导航栏图标明暗。
 */
@Composable
fun FlashTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) flashDarkColorScheme() else flashLightColorScheme()
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

private fun flashDarkColorScheme() =
    darkColorScheme(
        primary = DarkPrimary,
        onPrimary = DarkOnPrimary,
        primaryContainer = DarkPrimaryContainer,
        onPrimaryContainer = DarkOnPrimaryContainer,
        inversePrimary = DarkInversePrimary,
        secondary = DarkSecondary,
        onSecondary = DarkOnSecondary,
        secondaryContainer = DarkSecondaryContainer,
        onSecondaryContainer = DarkOnSecondaryContainer,
        tertiary = DarkTertiary,
        onTertiary = DarkOnTertiary,
        tertiaryContainer = DarkTertiaryContainer,
        onTertiaryContainer = DarkOnTertiaryContainer,
        background = DarkBackground,
        onBackground = DarkOnBackground,
        surface = DarkSurface,
        onSurface = DarkOnSurface,
        surfaceVariant = DarkSurfaceVariant,
        onSurfaceVariant = DarkOnSurfaceVariant,
        surfaceTint = DarkSurfaceTint,
        inverseSurface = DarkInverseSurface,
        inverseOnSurface = DarkInverseOnSurface,
        error = DarkError,
        onError = DarkOnError,
        errorContainer = DarkErrorContainer,
        onErrorContainer = DarkOnErrorContainer,
        outline = DarkOutline,
        outlineVariant = DarkOutlineVariant,
        scrim = DarkScrim,
        surfaceBright = DarkSurfaceBright,
        surfaceContainer = DarkSurfaceContainer,
        surfaceContainerHigh = DarkSurfaceContainerHigh,
        surfaceContainerHighest = DarkSurfaceContainerHighest,
        surfaceContainerLow = DarkSurfaceContainerLow,
        surfaceContainerLowest = DarkSurfaceContainerLowest,
        surfaceDim = DarkSurfaceDim,
        primaryFixed = DarkPrimaryFixed,
        primaryFixedDim = DarkPrimaryFixedDim,
        onPrimaryFixed = DarkOnPrimaryFixed,
        onPrimaryFixedVariant = DarkOnPrimaryFixedVariant,
        secondaryFixed = DarkSecondaryFixed,
        secondaryFixedDim = DarkSecondaryFixedDim,
        onSecondaryFixed = DarkOnSecondaryFixed,
        onSecondaryFixedVariant = DarkOnSecondaryFixedVariant,
        tertiaryFixed = DarkTertiaryFixed,
        tertiaryFixedDim = DarkTertiaryFixedDim,
        onTertiaryFixed = DarkOnTertiaryFixed,
        onTertiaryFixedVariant = DarkOnTertiaryFixedVariant,
    )

private fun flashLightColorScheme() =
    lightColorScheme(
        primary = LightPrimary,
        onPrimary = LightOnPrimary,
        primaryContainer = LightPrimaryContainer,
        onPrimaryContainer = LightOnPrimaryContainer,
        inversePrimary = LightInversePrimary,
        secondary = LightSecondary,
        onSecondary = LightOnSecondary,
        secondaryContainer = LightSecondaryContainer,
        onSecondaryContainer = LightOnSecondaryContainer,
        tertiary = LightTertiary,
        onTertiary = LightOnTertiary,
        tertiaryContainer = LightTertiaryContainer,
        onTertiaryContainer = LightOnTertiaryContainer,
        background = LightBackground,
        onBackground = LightOnBackground,
        surface = LightSurface,
        onSurface = LightOnSurface,
        surfaceVariant = LightSurfaceVariant,
        onSurfaceVariant = LightOnSurfaceVariant,
        surfaceTint = LightSurfaceTint,
        inverseSurface = LightInverseSurface,
        inverseOnSurface = LightInverseOnSurface,
        error = LightError,
        onError = LightOnError,
        errorContainer = LightErrorContainer,
        onErrorContainer = LightOnErrorContainer,
        outline = LightOutline,
        outlineVariant = LightOutlineVariant,
        scrim = LightScrim,
        surfaceBright = LightSurfaceBright,
        surfaceContainer = LightSurfaceContainer,
        surfaceContainerHigh = LightSurfaceContainerHigh,
        surfaceContainerHighest = LightSurfaceContainerHighest,
        surfaceContainerLow = LightSurfaceContainerLow,
        surfaceContainerLowest = LightSurfaceContainerLowest,
        surfaceDim = LightSurfaceDim,
        primaryFixed = LightPrimaryFixed,
        primaryFixedDim = LightPrimaryFixedDim,
        onPrimaryFixed = LightOnPrimaryFixed,
        onPrimaryFixedVariant = LightOnPrimaryFixedVariant,
        secondaryFixed = LightSecondaryFixed,
        secondaryFixedDim = LightSecondaryFixedDim,
        onSecondaryFixed = LightOnSecondaryFixed,
        onSecondaryFixedVariant = LightOnSecondaryFixedVariant,
        tertiaryFixed = LightTertiaryFixed,
        tertiaryFixedDim = LightTertiaryFixedDim,
        onTertiaryFixed = LightOnTertiaryFixed,
        onTertiaryFixedVariant = LightOnTertiaryFixedVariant,
    )
