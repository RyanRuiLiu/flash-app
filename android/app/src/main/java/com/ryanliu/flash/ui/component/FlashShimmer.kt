package com.ryanliu.flash.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.ryanliu.flash.ui.theme.Tokens
import com.valentinilk.shimmer.ShimmerBounds
import com.valentinilk.shimmer.defaultShimmerTheme
import com.valentinilk.shimmer.rememberShimmer
import com.valentinilk.shimmer.shimmer
import com.valentinilk.shimmer.shimmerSpec

private const val SHIMMER_DURATION_MILLIS = 800
private const val SHIMMER_DELAY_MILLIS = 700

/** 指标数值的加载占位扫光条：定宽短条，居中置于值槽位，多列并列时互不相连。 */
@Composable
fun FlashShimmerBar(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .requiredWidth(Tokens.ShimmerBarWidth)
                .requiredHeight(Tokens.ShimmerBarHeight)
                .clip(RoundedCornerShape(Tokens.ShimmerBarCornerRadius))
                .flashShimmer(),
    )
}

@Composable
private fun Modifier.flashShimmer(): Modifier {
    val theme =
        defaultShimmerTheme.copy(
            animationSpec =
                infiniteRepeatable(
                    animation =
                        shimmerSpec(
                            durationMillis = SHIMMER_DURATION_MILLIS,
                            easing = LinearEasing,
                            delayMillis = SHIMMER_DELAY_MILLIS,
                        ),
                    repeatMode = RepeatMode.Restart,
                ),
        )
    val shimmer = rememberShimmer(shimmerBounds = ShimmerBounds.View, theme = theme)
    return shimmer(shimmer).background(MaterialTheme.colorScheme.surfaceVariant)
}
