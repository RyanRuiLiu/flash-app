package com.ryanliu.flash.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 设计令牌：全应用唯一的间距与组件尺寸来源。
 *
 * 新界面禁止直接书写裸 dp；需要新尺寸时先在此定义具名令牌再引用。
 */
internal object Tokens {
    /** 行内小间距（提示文字、卡片行）。 */
    val SpacingXSmall: Dp = 8.dp

    /** 块间距（弹层按钮之间、分区块之间）。 */
    val SpacingMedium: Dp = 12.dp

    /** 页面与卡片水平边距。 */
    val SpacingLarge: Dp = 16.dp

    /** 统计表首列宽（时段名与小票值）。 */
    val StatPeriodColumnWidth: Dp = 88.dp

    /** 统计加载小圆圈尺寸。 */
    val StatSpinnerSize: Dp = 14.dp

    /** 统计加载小圆圈线宽。 */
    val StatSpinnerStroke: Dp = 2.dp
}
