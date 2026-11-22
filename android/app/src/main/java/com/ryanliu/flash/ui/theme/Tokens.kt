package com.ryanliu.flash.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 设计令牌：全应用唯一的间距与组件尺寸来源。
 *
 * 新界面禁止直接书写裸 dp；需要新尺寸时先在此定义具名令牌再引用。
 */
internal object Tokens {
    /** 行内小间距（提示文字、卡片行、指标表头与首行间距）。 */
    val SpacingXSmall: Dp = 8.dp

    /** 行内微间距（指标行之间的行距）。 */
    val SpacingTiny: Dp = 4.dp

    /** 块间距（弹层按钮之间、分区块之间、首页卡片间距）。 */
    val SpacingMedium: Dp = 12.dp

    /** 页面与卡片水平边距。 */
    val SpacingLarge: Dp = 16.dp

    /** 弹层与说明文案边距。 */
    val SpacingXLarge: Dp = 24.dp

    /** 弹层内容底部留白。 */
    val SheetContentBottomPadding: Dp = 32.dp

    /** 下拉刷新触发距离。 */
    val PullToRefreshThreshold: Dp = 48.dp

    /** 列表行最小高度（Material 3 列表项基准）。 */
    val ListRowMinHeight: Dp = 56.dp

    /** 指标列水平内边距。 */
    val MetricColumnHorizontalPadding: Dp = 8.dp

    /** 设备格网格横向间距。 */
    val QuickGridSpacing: Dp = 6.dp

    /** 设备格图标尺寸（设备控制卡、洗衣机卡）。 */
    val QuickCellIconSize: Dp = 20.dp

    /** 设备格进行中指示环粗细。 */
    val QuickCellProgressStroke: Dp = 2.dp

    /** 主按钮内测价转圈尺寸（恒定占位，防文字位移）。 */
    val ButtonProgressSize: Dp = 16.dp

    /** 主按钮内测价转圈粗细。 */
    val ButtonProgressStroke: Dp = 2.dp

    /** 指标加载扫光条尺寸与圆角。 */
    val ShimmerBarWidth: Dp = 36.dp
    val ShimmerBarHeight: Dp = 12.dp
    val ShimmerBarCornerRadius: Dp = 4.dp

    /** 延长服务激活时卡片边框宽度。 */
    val HoldBorderWidth: Dp = 2.dp
}
