package com.ryanliu.flash.shower.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val DOOR_RING_VISUAL_SIZE_DP = 38
private const val DOOR_RING_STROKE_DP = 4
private const val DOOR_RING_HOST_SIZE_DP = 40
private const val OUTER_STROKE_DP = 1
private const val DISK_EDGE_RELATIVE_ALPHA = 0.7f
private const val DISK_CENTER_RELATIVE_ALPHA = 0.5f
private const val TRACK_RELATIVE_ALPHA = 0.7f
private const val OUTER_STROKE_COLOR_ALPHA = 0.7f

/** 水控授权描边色：紫（仅在未占用的喷头上显示）。 */
private val WATER_STROKE_COLOR = Color(0xFFA855F7)
private const val INDETERMINATE_ROTATION_MILLIS = 700
private const val FULL_CIRCLE_DEGREES = 360f
private const val OUTER_STROKE_ALPHA_EPSILON = 0.01f
private const val ARC_START_DEGREES = -90f
private const val INDETERMINATE_SWEEP_DEGREES = 90f

/**
 * 喷头环 / 内容槽统一内容变动动效。
 *
 * 状态色、dim、数字色、「我的」描边显现、内容槽相位共用同一时长与缓动。
 * 进度弧按秒读取服务端时间直接绘制，不参与补间。
 */
internal object ShowerDoorRingMotion {
    /** 统一内容变动补间时长（毫秒）。 */
    const val CONTENT_MOTION_MILLIS = 250

    /** 统一 float 补间（「我的」描边显现 / 内容槽相位 fade）。 */
    fun floatTween(): TweenSpec<Float> =
        tween(durationMillis = CONTENT_MOTION_MILLIS, easing = FastOutSlowInEasing)

    /** 统一颜色补间（状态色 / 数字色）。 */
    fun colorTween(): TweenSpec<Color> =
        tween(durationMillis = CONTENT_MOTION_MILLIS, easing = FastOutSlowInEasing)
}

/** 喷头进度环：38dp 进度可视 + 环外描边宿主（红=我们的会话；紫=水控授权）+ M3 圆形 ripple。 */
@Composable
internal fun ShowerDoorProgressRing(
    doorNo: Int,
    stateColor: Color,
    progressProvider: () -> Float,
    isMine: Boolean,
    waterStroke: Boolean,
    showIndeterminate: Boolean,
    doorNumberColor: Color,
    clickEnabled: Boolean,
    contentDescriptionProvider: () -> String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val density = LocalDensity.current
    val visualSizeMinPx = with(density) { DOOR_RING_VISUAL_SIZE_DP.dp.toPx() }
    val animated =
        rememberAnimatedRingState(
            stateColor = stateColor,
            doorNumberColor = doorNumberColor,
            isMine = isMine,
            waterStroke = waterStroke,
        )
    val indeterminateRotation = rememberIndeterminateRotation(active = showIndeterminate)
    Box(
        modifier = Modifier.size(DOOR_RING_HOST_SIZE_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        ShowerDoorRingCanvas(
            visualSizeMinPx = visualSizeMinPx,
            state = animated,
            progressProvider = progressProvider,
            showIndeterminate = showIndeterminate,
            indeterminateRotation = indeterminateRotation,
        )
        ShowerDoorNumberOverlay(
            doorNo = doorNo,
            doorNumberColor = animated.doorNumberColor,
            clickEnabled = clickEnabled,
            contentDescriptionProvider = contentDescriptionProvider,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    }
}

/** 环动画值快照（仅静态视觉参数，进度在绘制阶段读取）。 */
private data class RingAnimState(
    val stateColor: Color,
    val doorNumberColor: Color,
    val mineStrokeColor: Color,
    val waterStrokeColor: Color,
    val mineStrokeAlpha: Float,
    val waterStrokeAlpha: Float,
)

/** 环外描边动画值：颜色常驻（error/primary × α），显现系数随标记补间。 */
@Composable
private fun rememberOuterStrokeAnim(
    isMine: Boolean,
    waterStroke: Boolean,
): Pair<Pair<Color, Float>, Pair<Color, Float>> {
    val colorSpec = ShowerDoorRingMotion.colorTween()
    val floatSpec = ShowerDoorRingMotion.floatTween()
    val animatedMineColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.error.copy(alpha = OUTER_STROKE_COLOR_ALPHA),
        animationSpec = colorSpec,
        label = "showerRingMineStrokeColor",
    )
    val animatedWaterColor by animateColorAsState(
        targetValue = WATER_STROKE_COLOR.copy(alpha = OUTER_STROKE_COLOR_ALPHA),
        animationSpec = colorSpec,
        label = "showerRingWaterStrokeColor",
    )
    val animatedMineAlpha by animateFloatAsState(
        targetValue = if (isMine) 1f else 0f,
        animationSpec = floatSpec,
        label = "showerRingMineStrokeAlpha",
    )
    val animatedWaterAlpha by animateFloatAsState(
        targetValue = if (waterStroke) 1f else 0f,
        animationSpec = floatSpec,
        label = "showerRingWaterStrokeAlpha",
    )
    return (animatedMineColor to animatedMineAlpha) to (animatedWaterColor to animatedWaterAlpha)
}

@Composable
private fun rememberAnimatedRingState(
    stateColor: Color,
    doorNumberColor: Color,
    isMine: Boolean,
    waterStroke: Boolean,
): RingAnimState {
    val colorSpec = ShowerDoorRingMotion.colorTween()
    val animatedStateColor by animateColorAsState(
        targetValue = stateColor,
        animationSpec = colorSpec,
        label = "showerRingStateColor",
    )
    val animatedDoorNumberColor by animateColorAsState(
        targetValue = doorNumberColor,
        animationSpec = colorSpec,
        label = "showerRingDoorNumberColor",
    )
    val (mine, water) = rememberOuterStrokeAnim(isMine = isMine, waterStroke = waterStroke)
    return RingAnimState(
        stateColor = animatedStateColor,
        doorNumberColor = animatedDoorNumberColor,
        mineStrokeColor = mine.first,
        waterStrokeColor = water.first,
        mineStrokeAlpha = mine.second,
        waterStrokeAlpha = water.second,
    )
}

/** 仅命令进行中的喷头格持有不确定旋转动画；空闲格不创建动画节点。 */
@Composable
private fun rememberIndeterminateRotation(active: Boolean): State<Float>? {
    if (!active) {
        return null
    }
    val transition = rememberInfiniteTransition(label = "showerRing")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = FULL_CIRCLE_DEGREES,
        animationSpec =
            infiniteRepeatable(
                animation =
                    tween(
                        durationMillis = INDETERMINATE_ROTATION_MILLIS,
                        easing = LinearEasing,
                    ),
                repeatMode = RepeatMode.Restart,
            ),
        label = "showerRingRotation",
    )
}

@Composable
private fun ShowerDoorRingCanvas(
    visualSizeMinPx: Float,
    state: RingAnimState,
    progressProvider: () -> Float,
    showIndeterminate: Boolean,
    indeterminateRotation: State<Float>?,
) {
    Canvas(modifier = Modifier.fillMaxSize().graphicsLayer()) {
        val center = Offset(x = size.width / 2f, y = size.height / 2f)
        val visualPx = visualSizeMinPx.coerceAtMost(size.minDimension).coerceAtLeast(0f)
        val strokeRadius = (visualPx / 2f - DOOR_RING_STROKE_DP.dp.toPx() / 2f).coerceAtLeast(0f)
        val diskRadius = (visualPx / 2f - DOOR_RING_STROKE_DP.dp.toPx()).coerceAtLeast(0f)
        val mineRadius = (visualPx / 2f + OUTER_STROKE_DP.dp.toPx() / 2f).coerceAtLeast(0f)
        val arcTopLeft =
            Offset(
                x = center.x - strokeRadius,
                y = center.y - strokeRadius,
            )
        val arcSize =
            Size(
                width = strokeRadius * 2f,
                height = strokeRadius * 2f,
            )
        drawRingDisk(center = center, radius = diskRadius, state = state)
        drawRingTrack(topLeft = arcTopLeft, ringSize = arcSize, state = state)
        drawOuterStroke(center = center, radius = mineRadius, state = state)
        if (showIndeterminate) {
            // 在绘制阶段读取动画状态，避免每帧触发重组与布局。
            rotate(degrees = indeterminateRotation?.value ?: 0f, pivot = center) {
                drawProgressArc(
                    topLeft = arcTopLeft,
                    ringSize = arcSize,
                    color = state.stateColor,
                    startAngle = ARC_START_DEGREES,
                    sweepAngle = INDETERMINATE_SWEEP_DEGREES,
                )
            }
        } else {
            // 在绘制阶段读取秒级时间，仅失效绘制而不触发重组。
            val sweep = progressProvider().coerceIn(0f, 1f) * FULL_CIRCLE_DEGREES
            if (sweep > 0f) {
                drawProgressArc(
                    topLeft = arcTopLeft,
                    ringSize = arcSize,
                    color = state.stateColor,
                    startAngle = ARC_START_DEGREES,
                    sweepAngle = sweep,
                )
            }
        }
    }
}

private fun DrawScope.drawRingDisk(
    center: Offset,
    radius: Float,
    state: RingAnimState,
) {
    drawCircle(
        brush =
            Brush.radialGradient(
                colors =
                    listOf(
                        showerDoorRingPaintColor(state.stateColor, DISK_CENTER_RELATIVE_ALPHA),
                        showerDoorRingPaintColor(state.stateColor, DISK_EDGE_RELATIVE_ALPHA),
                    ),
                center = center,
                radius = radius.coerceAtLeast(1f),
            ),
        radius = radius,
        center = center,
    )
}

private fun DrawScope.drawRingTrack(
    topLeft: Offset,
    ringSize: Size,
    state: RingAnimState,
) {
    drawProgressArc(
        topLeft = topLeft,
        ringSize = ringSize,
        color = showerDoorRingPaintColor(state.stateColor, TRACK_RELATIVE_ALPHA),
        startAngle = 0f,
        sweepAngle = FULL_CIRCLE_DEGREES,
    )
}

/** 分层色：在状态色已有 alpha（含弱化）上**乘**系数；覆盖 α 会冲掉弱化。 */
private fun showerDoorRingPaintColor(
    stateColor: Color,
    layerAlpha: Float,
): Color =
    stateColor.copy(
        alpha = (stateColor.alpha * layerAlpha.coerceIn(0f, 1f)).coerceIn(0f, 1f),
    )

/** 环外描边：红（我们的会话）与紫（水控授权）互斥，由调用方保证不同时出现。 */
private fun DrawScope.drawOuterStroke(
    center: Offset,
    radius: Float,
    state: RingAnimState,
) {
    val mineAlpha = state.mineStrokeAlpha.coerceIn(0f, 1f)
    val waterAlpha = state.waterStrokeAlpha.coerceIn(0f, 1f)
    if (mineAlpha >= OUTER_STROKE_ALPHA_EPSILON) {
        drawCircle(
            color = state.mineStrokeColor.copy(alpha = state.mineStrokeColor.alpha * mineAlpha),
            radius = radius,
            center = center,
            style =
                Stroke(
                    width = OUTER_STROKE_DP.dp.toPx(),
                    cap = StrokeCap.Round,
                ),
        )
    } else if (waterAlpha >= OUTER_STROKE_ALPHA_EPSILON) {
        drawCircle(
            color = state.waterStrokeColor.copy(alpha = state.waterStrokeColor.alpha * waterAlpha),
            radius = radius,
            center = center,
            style =
                Stroke(
                    width = OUTER_STROKE_DP.dp.toPx(),
                    cap = StrokeCap.Round,
                ),
        )
    }
}

private fun DrawScope.drawProgressArc(
    topLeft: Offset,
    ringSize: Size,
    color: Color,
    startAngle: Float,
    sweepAngle: Float,
) {
    drawArc(
        color = color,
        startAngle = startAngle,
        sweepAngle = sweepAngle,
        useCenter = false,
        topLeft = topLeft,
        size = ringSize,
        style =
            Stroke(
                width = DOOR_RING_STROKE_DP.dp.toPx(),
                cap = StrokeCap.Round,
            ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShowerDoorNumberOverlay(
    doorNo: Int,
    doorNumberColor: Color,
    clickEnabled: Boolean,
    contentDescriptionProvider: () -> String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // 秒级时间只在此处读取，使无障碍文案刷新仅重组本叶子节点，不触发环绘制子树重组。
    val contentDescription = contentDescriptionProvider()
    val interactionSource = remember { MutableInteractionSource() }
    val doorNumberStyle =
        MaterialTheme.typography.titleMedium.copy(
            lineHeight = MaterialTheme.typography.titleMedium.fontSize,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle =
                LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
        )
    Box(
        modifier =
            Modifier
                .size(DOOR_RING_VISUAL_SIZE_DP.dp)
                .clip(CircleShape)
                .semantics { this.contentDescription = contentDescription }
                .combinedClickable(
                    enabled = clickEnabled,
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = doorNo.toString(),
            style = doorNumberStyle,
            color = doorNumberColor,
            textAlign = TextAlign.Center,
        )
    }
}
