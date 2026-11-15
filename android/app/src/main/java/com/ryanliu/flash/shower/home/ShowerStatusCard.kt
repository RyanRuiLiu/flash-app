package com.ryanliu.flash.shower.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.shower.data.ShowerCredentials
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.shower.data.isWaterAuthorized
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashShimmerBlock
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.isActive

private const val TICK_INTERVAL_MS = 1_000L
private const val MILLIS_PER_SECOND = 1000.0
private const val DOOR_CONTENT_SLOT_HEIGHT_DP = 40
private const val LOADING_CONTENT_DESCRIPTION = "加载中"

/** 浴室状态主页卡（纯展示 + 圆环点击；刷新由协调器编排）。 */
@Composable
fun ShowerStatusCard(
    modifier: Modifier = Modifier,
    viewModel: ShowerStatusCardViewModel = hiltViewModel(),
) {
    val repository = viewModel.repository
    val hasCompletedLiveRefresh by
        repository.hasCompletedLiveRefresh.collectAsStateWithLifecycle()
    val isLiveRefreshInFlight by
        repository.isLiveRefreshInFlight.collectAsStateWithLifecycle()
    val liveRefreshFailed by repository.liveRefreshFailed.collectAsStateWithLifecycle()
    val deviceOnline by repository.deviceOnline.collectAsStateWithLifecycle()
    val doors by repository.doors.collectAsStateWithLifecycle()
    val clockSkewSeconds by repository.clockSkewSeconds.collectAsStateWithLifecycle()
    val pendingDoorNos by viewModel.commandCoordinator.pendingDoorNos.collectAsStateWithLifecycle()
    val waterPendingDoorNos by
        viewModel.commandCoordinator.waterPendingDoorNos.collectAsStateWithLifecycle()
    val waterBoardStatuses by
        viewModel.commandCoordinator.waterBoardStatuses.collectAsStateWithLifecycle()
    val credentials by repository.credentials.collectAsStateWithLifecycle()

    val displayPhase =
        ShowerDoorStatePresentation.resolveContentPhase(
            liveRefreshFailed = liveRefreshFailed,
            hasCompletedLiveRefresh = hasCompletedLiveRefresh,
            isLiveRefreshInFlight = isLiveRefreshInFlight,
            deviceOnline = deviceOnline,
            doors = doors,
        )

    // 进组合即请求 Ensure：连接健康时为 no-op，仅冷启动/失效时触发重连。
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    FlashToastEffect(repository.liveRefreshErrors)
    FlashToastEffect(viewModel.messageBus.asFlow())

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge),
        ) {
            ShowerStatusContentSlot(
                displayPhase = displayPhase,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                credentials = credentials,
                pendingDoorNos = pendingDoorNos,
                waterPendingDoorNos = waterPendingDoorNos,
                waterBoardStatuses = waterBoardStatuses,
                onDoorClick = viewModel.commandCoordinator::onDoorClick,
                onDoorLongClick = viewModel.commandCoordinator::onDoorLongClick,
            )
        }
    }
}

@Composable
private fun ShowerStatusContentSlot(
    displayPhase: ShowerStatusContentPhase,
    doors: List<ShowerDoor>,
    clockSkewSeconds: Double,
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
            Modifier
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
                ShowerDoorGridStatusMessage(text = phase.text)
            }

            ShowerStatusContentPhase.Grid -> {
                ShowerDoorGrid(
                    doors = doors,
                    clockSkewSeconds = clockSkewSeconds,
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
    clockSkewSeconds: Double,
    credentials: ShowerCredentials,
    pendingDoorNos: Set<Int>,
    waterPendingDoorNos: Set<Int>,
    waterBoardStatuses: Map<Int, Int>,
    onDoorClick: (ShowerDoor) -> Unit,
    onDoorLongClick: (ShowerDoor) -> Unit,
) {
    var tickEpoch by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (isActive) {
            tickEpoch = System.currentTimeMillis()
            delay(TICK_INTERVAL_MS)
        }
    }
    val serverNowSeconds =
        remember(tickEpoch, clockSkewSeconds) {
            floor(System.currentTimeMillis() / MILLIS_PER_SECOND - clockSkewSeconds).toLong()
        }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Tokens.QuickGridSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        doors.forEach { door ->
            ShowerDoorCell(
                door = door,
                serverNowSeconds = serverNowSeconds,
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
    serverNowSeconds: Long,
    credentials: ShowerCredentials,
    pendingDoorNos: Set<Int>,
    waterPendingDoorNos: Set<Int>,
    waterBoardStatuses: Map<Int, Int>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPending = door.doorNo in pendingDoorNos
    val isWaterPending = door.doorNo in waterPendingDoorNos
    val stateColor = showerDoorStateColor(state = door.state)
    val progress = ShowerDoorStatePresentation.progressFraction(door, serverNowSeconds)
    val legendLabel = ShowerDoorStatePresentation.legendLabel(state = door.state)
    val assignedDuration =
        ShowerDoorClickActions.assignedDurationSeconds(door, serverNowSeconds)
    val isMine =
        door.certno.isNotBlank() && credentials.pairs.any { pair -> pair.studentId == door.certno }
    // 水控描边：板授权位开（仅合法状态字节可信）且 门域未占用 且 无红描边（红优先）。
    val waterAuthorized = isWaterAuthorized(waterBoardStatuses[door.doorNo])
    val showWaterStroke =
        waterAuthorized && !isMine && !ShowerDoorClickActions.isOccupiedState(door.state)
    val doorNumberColor = MaterialTheme.colorScheme.onSurface
    val cellContentDescription =
        buildString {
            append("${door.doorNo}号，$legendLabel")
            if (ShowerDoorClickActions.showAssignedDuration(door.state)) {
                append("，分配")
                append(ShowerDoorClickActions.formatDuration(assignedDuration))
            }
            if (isPending || isWaterPending) {
                append("，")
                append(ShowerDoorInFlightPresentation.IN_FLIGHT_CONTENT_DESCRIPTION_SUFFIX)
            }
        }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        ShowerDoorProgressRing(
            doorNo = door.doorNo,
            stateColor = stateColor,
            progress = progress,
            isMine = isMine,
            waterStroke = showWaterStroke,
            showIndeterminate = isPending || isWaterPending,
            doorNumberColor = doorNumberColor,
            // 进行中格自禁重复操作；其余格不受影响，可并行操作其它喷头。
            clickEnabled = !isPending && !isWaterPending,
            contentDescription = cellContentDescription,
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
