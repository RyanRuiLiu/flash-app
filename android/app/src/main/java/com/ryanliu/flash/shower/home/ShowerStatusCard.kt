package com.ryanliu.flash.shower.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.ShowerHoldState
import com.ryanliu.flash.shower.data.ShowerLiveState
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashShimmerBlock
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerStatusCard")

private const val TICK_INTERVAL_MS = 1_000L
private const val MILLIS_PER_SECOND = 1000.0
private const val DOOR_CONTENT_SLOT_HEIGHT_DP = 40
private const val LOADING_CONTENT_DESCRIPTION = "加载中"

private fun currentServerNowSeconds(clockSkewSeconds: Double): Long =
    floor(System.currentTimeMillis() / MILLIS_PER_SECOND - clockSkewSeconds).toLong()

private data class ShowerStatusDisplayState(
    val phase: ShowerStatusContentPhase,
    val doors: List<ShowerDoor>,
)

private fun ShowerLiveState.toDisplayState(): ShowerStatusDisplayState =
    ShowerStatusDisplayState(
        phase =
            ShowerDoorStatePresentation.resolveContentPhase(
                liveRefreshFailed = liveRefreshFailed,
                hasCompletedLiveRefresh = hasCompletedLiveRefresh,
                isLiveRefreshInFlight = isLiveRefreshInFlight,
                deviceOnline = deviceOnline,
                doors = doors,
            ),
        doors = doors,
    )

/** 浴室状态主页卡（纯展示 + 圆环点击；刷新由协调器编排）。 */
@Composable
fun ShowerStatusCard(
    modifier: Modifier = Modifier,
    viewModel: ShowerStatusCardViewModel = hiltViewModel(),
) {
    val repository = viewModel.repository
    val displayStateFlow =
        remember(repository) {
            repository.liveState.map(ShowerLiveState::toDisplayState).distinctUntilChanged()
        }
    val initialDisplayState = remember(repository) { repository.liveState.value.toDisplayState() }
    val displayState by
        displayStateFlow.collectAsStateWithLifecycle(initialValue = initialDisplayState)
    // 时钟偏差只在秒级 ticker 的读取阶段消费，避免 WSS 每次校准触发整卡重组。
    val clockSkewState = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(repository) {
        repository.liveState
            .map { state -> state.clockSkewSeconds }
            .distinctUntilChanged()
            .collect { skew -> clockSkewState.doubleValue = skew }
    }
    val pendingDoorNos by viewModel.commandCoordinator.pendingDoorNos.collectAsStateWithLifecycle()
    val waterPendingDoorNos by
        viewModel.commandCoordinator.waterPendingDoorNos.collectAsStateWithLifecycle()
    val waterBoardStatuses by
        viewModel.commandCoordinator.waterBoardStatuses.collectAsStateWithLifecycle()
    val credentials by repository.credentials.collectAsStateWithLifecycle()
    val holdState by repository.holdState.collectAsStateWithLifecycle()

    val displayPhase = displayState.phase
    val doors = displayState.doors

    FlashToastEffect(viewModel.messageBus.asFlow())

    val haptics = LocalHapticFeedback.current
    var slotBoundsInCard by remember { mutableStateOf<Rect?>(null) }
    val currentPhase by rememberUpdatedState(displayPhase)
    FlashElevatedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .showerHoldToggleGesture(
                    isGridPhase = { currentPhase == ShowerStatusContentPhase.Grid },
                    slotBoundsInCard = { slotBoundsInCard },
                    onLongPress = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.toggleHold()
                    },
                ),
        borderColor = rememberHoldBorderColor(holdState),
    ) {
        ShowerStatusCardContent(
            displayPhase = displayPhase,
            doors = doors,
            clockSkewState = clockSkewState,
            credentials = credentials,
            pendingDoorNos = pendingDoorNos,
            waterPendingDoorNos = waterPendingDoorNos,
            waterBoardStatuses = waterBoardStatuses,
            onDoorClick = viewModel.commandCoordinator::onDoorClick,
            onDoorLongClick = viewModel.commandCoordinator::onDoorLongClick,
            onSlotPositioned = { slotBoundsInCard = it },
        )
    }
}

/** 卡片内容列：状态槽与门格网格；槽位边界回传供长按手势做区域判定。 */
@Composable
private fun ShowerStatusCardContent(
    displayPhase: ShowerStatusContentPhase,
    doors: List<ShowerDoor>,
    clockSkewState: State<Double>,
    credentials: ShowerCredentials,
    pendingDoorNos: Set<Int>,
    waterPendingDoorNos: Set<Int>,
    waterBoardStatuses: Map<Int, Int>,
    onDoorClick: (ShowerDoor) -> Unit,
    onDoorLongClick: (ShowerDoor) -> Unit,
    onSlotPositioned: (Rect) -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(Tokens.SpacingLarge)
                .onGloballyPositioned { coordinates ->
                    onSlotPositioned(coordinates.boundsInParent())
                },
    ) {
        ShowerStatusContentSlot(
            displayPhase = displayPhase,
            doors = doors,
            clockSkewState = clockSkewState,
            credentials = credentials,
            pendingDoorNos = pendingDoorNos,
            waterPendingDoorNos = waterPendingDoorNos,
            waterBoardStatuses = waterBoardStatuses,
            onDoorClick = onDoorClick,
            onDoorLongClick = onDoorLongClick,
        )
    }
}

/**
 * 延长服务边框颜色补间：待生效用 tertiary，布防/生效中用 error，未建立透明。
 * 与模块 250ms 补间惯例一致。
 */
@Composable
private fun rememberHoldBorderColor(state: ShowerHoldState): Color =
    animateColorAsState(
        targetValue =
            when (state) {
                ShowerHoldState.NONE -> Color.Transparent
                ShowerHoldState.PENDING -> MaterialTheme.colorScheme.tertiary
                ShowerHoldState.ARMING, ShowerHoldState.APPLIED -> MaterialTheme.colorScheme.error
            },
        animationSpec = ShowerDoorRingMotion.colorTween(),
        label = "showerHoldBorderColor",
    ).value

@Composable
private fun ShowerStatusContentSlot(
    modifier: Modifier = Modifier,
    displayPhase: ShowerStatusContentPhase,
    doors: List<ShowerDoor>,
    clockSkewState: State<Double>,
    credentials: ShowerCredentials,
    pendingDoorNos: Set<Int>,
    waterPendingDoorNos: Set<Int>,
    waterBoardStatuses: Map<Int, Int>,
    onDoorClick: (ShowerDoor) -> Unit,
    onDoorLongClick: (ShowerDoor) -> Unit,
) {
    val phaseMotion = ShowerDoorRingMotion.floatTween()
    AnimatedContent(
        targetState = displayPhase,
        modifier =
            modifier
                .fillMaxWidth()
                .height(DOOR_CONTENT_SLOT_HEIGHT_DP.dp),
        transitionSpec = {
            fadeIn(animationSpec = phaseMotion) togetherWith fadeOut(animationSpec = phaseMotion)
        },
        label = "showerDoorContentPhase",
        contentAlignment = Alignment.Center,
    ) { phase ->
        when (phase) {
            ShowerStatusContentPhase.Loading -> {
                FlashShimmerBlock(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .semantics { contentDescription = LOADING_CONTENT_DESCRIPTION },
                )
            }

            is ShowerStatusContentPhase.Message -> {
                LaunchedEffect(phase.text) {
                    OperationTrace.event(log, "user-message", "process", null, "{}", phase.text)
                }
                ShowerDoorGridStatusMessage(text = phase.text)
            }

            ShowerStatusContentPhase.Grid -> {
                ShowerDoorGrid(
                    doors = doors,
                    clockSkewState = clockSkewState,
                    credentials = credentials,
                    pendingDoorNos = pendingDoorNos,
                    waterPendingDoorNos = waterPendingDoorNos,
                    waterBoardStatuses = waterBoardStatuses,
                    onDoorClick = onDoorClick,
                    onDoorLongClick = onDoorLongClick,
                )
            }
        }
    }
}

@Composable
private fun ShowerDoorGrid(
    doors: List<ShowerDoor>,
    clockSkewState: State<Double>,
    credentials: ShowerCredentials,
    pendingDoorNos: Set<Int>,
    waterPendingDoorNos: Set<Int>,
    waterBoardStatuses: Map<Int, Int>,
    onDoorClick: (ShowerDoor) -> Unit,
    onDoorLongClick: (ShowerDoor) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Tokens.QuickGridSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        doors.forEach { door ->
            ShowerDoorCell(
                door = door,
                clockSkewState = clockSkewState,
                credentials = credentials,
                pendingDoorNos = pendingDoorNos,
                waterPendingDoorNos = waterPendingDoorNos,
                waterBoardStatuses = waterBoardStatuses,
                onClick = { onDoorClick(door) },
                onLongClick = { onDoorLongClick(door) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ShowerDoorCell(
    door: ShowerDoor,
    clockSkewState: State<Double>,
    credentials: ShowerCredentials,
    pendingDoorNos: Set<Int>,
    waterPendingDoorNos: Set<Int>,
    waterBoardStatuses: Map<Int, Int>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasActiveTimer =
        ShowerDoorClickActions.showAssignedDuration(door.state) && door.openTime > 0L
    // 使用 State 对象而非组合期读取：ticker 只写状态，进度与无障碍文案分别在绘制/叶子组合阶段读取。
    val serverNowSeconds = remember { mutableLongStateOf(currentServerNowSeconds(0.0)) }
    LaunchedEffect(hasActiveTimer) {
        if (hasActiveTimer) {
            while (isActive) {
                serverNowSeconds.longValue =
                    currentServerNowSeconds(clockSkewState.value)
                delay(TICK_INTERVAL_MS)
            }
        } else {
            serverNowSeconds.longValue = currentServerNowSeconds(clockSkewState.value)
        }
    }
    val chrome =
        ShowerDoorCellPresentation.resolveChrome(
            door = door,
            credentialPairs = credentials.pairs,
            pendingDoorNos = pendingDoorNos,
            waterPendingDoorNos = waterPendingDoorNos,
            waterBoardStatuses = waterBoardStatuses,
            stateColor = showerDoorStateColor(state = door.state),
        )
    Box(
        // 独立图层隔离每秒倒计时文本重绘，避免触发根节点整屏重录。
        modifier = modifier.fillMaxWidth().graphicsLayer(),
        contentAlignment = Alignment.Center,
    ) {
        ShowerDoorProgressRing(
            doorNo = door.doorNo,
            stateColor = chrome.stateColor,
            progressProvider = {
                ShowerDoorStatePresentation.progressFraction(door, serverNowSeconds.longValue)
            },
            isMine = chrome.isMine,
            waterStroke = chrome.showWaterStroke,
            showIndeterminate = chrome.showIndeterminate,
            doorNumberColor = MaterialTheme.colorScheme.onSurface,
            // 进行中格自禁重复操作；其余格不受影响，可并行操作其它喷头。
            clickEnabled = chrome.clickEnabled,
            contentDescriptionProvider = {
                ShowerDoorCellPresentation.resolveContentDescription(
                    door = door,
                    chrome = chrome,
                    serverNowSeconds = serverNowSeconds.longValue,
                )
            },
            onClick = onClick,
            onLongClick = onLongClick,
        )
    }
}

@Composable
private fun ShowerDoorGridStatusMessage(
    text: String,
    modifier: Modifier = Modifier,
) {
    val messageStyle =
        MaterialTheme.typography.titleMedium.copy(
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle =
                LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both,
                ),
        )
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = messageStyle,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 长按手势：Grid 相位下门格区域长按是水控（子级消费），仅门格以外触发切换。 */
private fun Modifier.showerHoldToggleGesture(
    isGridPhase: () -> Boolean,
    slotBoundsInCard: () -> Rect?,
    onLongPress: () -> Unit,
): Modifier =
    pointerInput(Unit) {
        detectTapGestures(
            onLongPress = { offset ->
                if (isGridPhase() && slotBoundsInCard()?.contains(offset) != false) {
                    return@detectTapGestures
                }
                onLongPress()
            },
        )
    }
