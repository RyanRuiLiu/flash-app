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
    /// 状态标识卡片边框宽度。
    static let holdBorderWidth: CGFloat = 1
    /// 卡片圆角。
    static let cardCornerRadius: CGFloat = 16
    /// 设备格圆角。
    static let smallCornerRadius: CGFloat = 10
}

/// 语义化文字样式：随系统动态字体缩放。
enum FlashTypography {
    static let titleLarge = Font.title2.weight(.semibold)
    static let titleMedium = Font.headline
    static let titleSmall = Font.subheadline.weight(.semibold)
    static let bodyLarge = Font.callout
    static let bodyMedium = Font.subheadline
    static let bodySmall = Font.footnote
    static let labelLarge = Font.subheadline.weight(.medium)
    static let labelMedium = Font.footnote.weight(.medium)
    static let labelSmall = Font.caption2.weight(.medium)
}

/// iOS 语义色板：黑白灰品牌基调，自动适配浅深色与增强对比度。
enum FlashColors {
    static let label = Color(uiColor: .label)
    static let secondaryLabel = Color(uiColor: .secondaryLabel)
    static let tertiaryLabel = Color(uiColor: .tertiaryLabel)
    static let accent = Color(uiColor: .label)
    static let onAccent = Color(uiColor: .systemBackground)
    static let background = Color(uiColor: .systemGroupedBackground)
    static let cardBackground = Color(uiColor: .secondarySystemGroupedBackground)
    static let fill = Color(uiColor: .tertiarySystemFill)
    static let error = Color(uiColor: .systemRed)
}