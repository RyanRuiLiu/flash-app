import SwiftUI
import UIKit

extension String {
    /// 去除首尾空白；结果为空串时返回 nil。
    var trimmedNonBlank: String? {
        let trimmed = trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}

/// 设计令牌：全应用唯一的间距与组件尺寸来源。
enum FlashTokens {
    /// 行内小间距（提示文字、卡片行、指标表头与首行间距）。
    static let spacingXSmall: CGFloat = 8
    /// 行内微间距（指标行之间的行距）。
    static let spacingTiny: CGFloat = 4
    /// 块间距（弹层按钮之间、分区块之间、首页卡片间距）。
    static let spacingMedium: CGFloat = 12
    /// 页面与卡片水平边距。
    static let spacingLarge: CGFloat = 16
    /// 弹层与说明文案边距。
    static let spacingXLarge: CGFloat = 24
    /// 弹层内容底部留白。
    static let sheetContentBottomPadding: CGFloat = 32
    /// 下拉刷新触发距离。
    static let pullToRefreshThreshold: CGFloat = 48
    /// 列表行最小高度。
    static let listRowMinHeight: CGFloat = 56
    /// 指标列水平内边距。
    static let metricColumnHorizontalPadding: CGFloat = 8
    /// 设备格网格横向间距。
    static let quickGridSpacing: CGFloat = 6
    /// 设备格图标尺寸。
    static let quickCellIconSize: CGFloat = 20
    /// 主按钮内测价转圈尺寸（恒定占位，防文字位移）。
    static let buttonProgressSize: CGFloat = 16
    /// 指标加载扫光条尺寸与圆角。
    static let shimmerBarWidth: CGFloat = 36
    static let shimmerBarHeight: CGFloat = 12
    static let shimmerBarCornerRadius: CGFloat = 4
    /// 状态标识卡片边框宽度。
    static let holdBorderWidth: CGFloat = 1
    /// 卡片圆角（对应 Material 3 medium shape）。
    static let cardCornerRadius: CGFloat = 16
    /// 设备格圆角（对应 small shape）。
    static let smallCornerRadius: CGFloat = 10
    /// 大圆角（对应 large shape）。
    static let largeCornerRadius: CGFloat = 22
}

/// 轻量字号体系：黑白灰方案无彩色层级，以加重字重传递视觉层级。
enum FlashTypography {
    static let titleLarge = Font.system(size: 22, weight: .semibold)
    static let titleMedium = Font.system(size: 16, weight: .semibold)
    static let titleSmall = Font.system(size: 14, weight: .medium)
    static let bodyLarge = Font.system(size: 16)
    static let bodyMedium = Font.system(size: 14)
    static let bodySmall = Font.system(size: 12)
    static let labelLarge = Font.system(size: 14, weight: .medium)
    static let labelMedium = Font.system(size: 12, weight: .medium)
    static let labelSmall = Font.system(size: 11, weight: .medium)
}

private func flashDynamicColor(light: UInt32, dark: UInt32) -> Color {
    Color(
        uiColor: UIColor { traits in
            traits.userInterfaceStyle == .dark ? UIColor(rgb: dark) : UIColor(rgb: light)
        }
    )
}

private extension UIColor {
    convenience init(rgb: UInt32) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255,
            green: CGFloat((rgb >> 8) & 0xFF) / 255,
            blue: CGFloat(rgb & 0xFF) / 255,
            alpha: 1
        )
    }
}

/// Zinc 中性色阶品牌配色：黑白灰为唯一基调，无品牌级强调色；Error 是唯一允许的彩色。
enum FlashColors {
    static let primary = flashDynamicColor(light: 0x18181B, dark: 0xFAFAFA)
    static let onPrimary = flashDynamicColor(light: 0xFAFAFA, dark: 0x18181B)
    static let primaryContainer = flashDynamicColor(light: 0x27272A, dark: 0x3F3F46)
    static let onPrimaryContainer = flashDynamicColor(light: 0xFAFAFA, dark: 0xE4E4E7)
    static let secondaryContainer = flashDynamicColor(light: 0xE4E4E7, dark: 0x3F3F46)
    static let onSecondaryContainer = flashDynamicColor(light: 0x18181B, dark: 0xE4E4E7)
    static let background = flashDynamicColor(light: 0xF4F4F5, dark: 0x0F0F11)
    static let onBackground = flashDynamicColor(light: 0x09090B, dark: 0xE4E4E7)
    static let surface = flashDynamicColor(light: 0xF4F4F5, dark: 0x0F0F11)
    static let onSurface = flashDynamicColor(light: 0x09090B, dark: 0xE4E4E7)
    static let surfaceVariant = flashDynamicColor(light: 0xE4E4E7, dark: 0x3F3F46)
    static let onSurfaceVariant = flashDynamicColor(light: 0x27272A, dark: 0xD4D4D8)
    static let inverseSurface = flashDynamicColor(light: 0x18181B, dark: 0xE4E4E7)
    static let inverseOnSurface = flashDynamicColor(light: 0xE4E4E7, dark: 0x18181B)
    static let error = flashDynamicColor(light: 0xDC2626, dark: 0xF87171)
    static let onError = flashDynamicColor(light: 0xFFFFFF, dark: 0x450A0A)
    static let errorContainer = flashDynamicColor(light: 0xFEE2E2, dark: 0x7F1D1D)
    static let onErrorContainer = flashDynamicColor(light: 0x7F1D1D, dark: 0xFECACA)
    static let outline = flashDynamicColor(light: 0x3F3F46, dark: 0xD4D4D8)
    static let outlineVariant = flashDynamicColor(light: 0xD4D4D8, dark: 0x52525B)
    static let surfaceContainer = flashDynamicColor(light: 0xE4E4E7, dark: 0x18181B)
    static let surfaceContainerLow = flashDynamicColor(light: 0xF4F4F5, dark: 0x0F0F11)
    static let surfaceContainerLowest = flashDynamicColor(light: 0xFFFFFF, dark: 0x050507)
    static let surfaceContainerHigh = flashDynamicColor(light: 0xD4D4D8, dark: 0x27272A)
    static let surfaceContainerHighest = flashDynamicColor(light: 0xBABAC1, dark: 0x3F3F46)

    /// 卡片容器色：恒比页面底亮一档（浅色白，深色 surfaceContainer）。
    static var cardContainer: Color {
        Color(
            uiColor: UIColor { traits in
                traits.userInterfaceStyle == .dark
                    ? UIColor(rgb: 0x18181B)
                    : UIColor(rgb: 0xFFFFFF)
            }
        )
    }

    /// 设备格容器色：比卡片高一档（浅 surfaceContainerLow，深 surfaceContainerHigh）。
    static var quickCellContainer: Color {
        Color(
            uiColor: UIColor { traits in
                traits.userInterfaceStyle == .dark
                    ? UIColor(rgb: 0x27272A)
                    : UIColor(rgb: 0xF4F4F5)
            }
        )
    }
}