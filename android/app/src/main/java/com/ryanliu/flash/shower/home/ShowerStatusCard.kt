package com.ryanliu.flash.shower.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.shower.data.ShowerDoor
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashShimmerBlock
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.isActive

private const val TICK_INTERVAL_MS = 1_000L
private const val MILLIS_PER_SECOND = 1000.0
private const val DOOR_CONTENT_SLOT_HEIGHT_DP = 40
private const val LEGEND_DOT_SIZE_DP = 8
private const val LEGEND_ITEM_GAP_DP = 8
private const val LEGEND_DOT_LABEL_GAP_DP = 2
private const val LEGEND_GRID_GAP_DP = 8
private const val DOOR_GRID_GAP_DP = 6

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
    val isCommandInFlight by viewModel.commandCoordinator.isInFlight.collectAsStateWithLifecycle()
    val pendingDoorNo by viewModel.commandCoordinator.pendingDoorNo.collectAsStateWithLifecycle()
    val credentials by repository.credentials.collectAsStateWithLifecycle()
    val context = LocalContext.current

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

    LaunchedEffect(repository.liveRefreshErrorMessage) {
        repository.liveRefreshErrorMessage.collect { text ->
            text?.let { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }
    LaunchedEffect(viewModel.messageBus) {
        viewModel.messageBus.asFlow().collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ShowerStatusLegend()
            ShowerStatusContentSlot(
                displayPhase = displayPhase,
                doors = doors,
                clockSkewSeconds = clockSkewSeconds,
                studentId = credentials.studentId.trim(),
                isCommandInFlight = isCommandInFlight,
                pendingDoorNo = pendingDoorNo,
                clickEnabled = true,
                onDoorClick = viewModel.commandCoordinator::onDoorClick,
            )
        }
    }
}

@Composable
private fun ShowerStatusContentSlot(
    displayPhase: ShowerStatusContentPhase,
    doors: List<ShowerDoor>,
    clockSkewSeconds: Double,
    studentId: String,
    isCommandInFlight: Boolean,
    pendingDoorNo: Int?,
    clickEnabled: Boolean,
    onDoorClick: (ShowerDoor) -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(DOOR_CONTENT_SLOT_HEIGHT_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (displayPhase) {
            ShowerStatusContentPhase.Loading -> {
                FlashShimmerBlock()
            }

            is ShowerStatusContentPhase.Message -> {
                Text(
                    text = displayPhase.text,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            ShowerStatusContentPhase.Grid -> {
                ShowerDoorGrid(
                    doors = doors,
                    clockSkewSeconds = clockSkewSeconds,
                    studentId = studentId,
                    isCommandInFlight = isCommandInFlight,
                    pendingDoorNo = pendingDoorNo,
                    clickEnabled = clickEnabled,
                    onDoorClick = onDoorClick,
                )
            }
        }
    }
}

@Composable
private fun ShowerStatusLegend() {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = LEGEND_GRID_GAP_DP.dp),
        horizontalArrangement =
            Arrangement.spacedBy(LEGEND_ITEM_GAP_DP.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShowerDoorStatePresentation.legendStates.forEach { state ->
            val color = showerDoorStateColor(state = state)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier
                            .size(LEGEND_DOT_SIZE_DP.dp)
                            .background(color = color, shape = CircleShape),
                )
                Text(
                    text = ShowerDoorStatePresentation.legendLabel(state = state),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = LEGEND_DOT_LABEL_GAP_DP.dp),
                )
            }
        }
    }
}

@Composable
private fun ShowerDoorGrid(
    doors: List<ShowerDoor>,
    clockSkewSeconds: Double,
    studentId: String,
    isCommandInFlight: Boolean,
    pendingDoorNo: Int?,
    clickEnabled: Boolean,
    onDoorClick: (ShowerDoor) -> Unit,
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
        horizontalArrangement = Arrangement.spacedBy(DOOR_GRID_GAP_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        doors.forEach { door ->
            ShowerDoorCell(
                door = door,
                serverNowSeconds = serverNowSeconds,
                studentId = studentId,
                isCommandInFlight = isCommandInFlight,
                pendingDoorNo = pendingDoorNo,
                clickEnabled = clickEnabled,
                onClick = { onDoorClick(door) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ShowerDoorCell(
    door: ShowerDoor,
    serverNowSeconds: Long,
    studentId: String,
    isCommandInFlight: Boolean,
    pendingDoorNo: Int?,
    clickEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stateColor = showerDoorStateColor(state = door.state)
    val stateColorDimmed =
        if (isCommandInFlight && pendingDoorNo != door.doorNo) {
            stateColor.copy(alpha = 0.4f)
        } else {
            stateColor
        }
    val progress = ShowerDoorStatePresentation.progressFraction(door, serverNowSeconds)
    val legendLabel = ShowerDoorStatePresentation.legendLabel(state = door.state)
    val assignedDuration =
        ShowerDoorClickActions.assignedDurationSeconds(door, serverNowSeconds)
    val isMine = studentId.isNotBlank() && door.certno == studentId
    val doorNumberColor =
        if (isCommandInFlight && pendingDoorNo != door.doorNo) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    val cellContentDescription =
        buildString {
            append("${door.doorNo}号，$legendLabel")
            if (ShowerDoorClickActions.showAssignedDuration(door.state)) {
                append("，分配")
                append(ShowerDoorClickActions.formatDuration(assignedDuration))
            }
            if (isCommandInFlight && pendingDoorNo == door.doorNo) {
                append("，正在处理")
            }
        }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        ShowerDoorProgressRing(
            doorNo = door.doorNo,
            stateColor = stateColorDimmed,
            progress = progress,
            isMine = isMine,
            showIndeterminate = isCommandInFlight && pendingDoorNo == door.doorNo,
            doorNumberColor = doorNumberColor,
            clickEnabled = clickEnabled,
            contentDescription = cellContentDescription,
            onClick = onClick,
        )
    }
}
