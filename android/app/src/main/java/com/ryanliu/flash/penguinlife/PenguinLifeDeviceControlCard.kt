package com.ryanliu.flash.penguinlife

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashShimmerBlock
import com.ryanliu.flash.ui.theme.Tokens

private const val DARK_CELL_LUMINANCE_THRESHOLD = 0.5f

private const val DISABLED_CONTAINER_ALPHA = 0.48f

private const val LABEL_STARTING = "解锁中"
private const val LABEL_RUNNING = "点击结算"
private const val LABEL_STOPPING = "结算中"

/** 设备控制卡：个人设备格，点击开停出水。 */
@Composable
fun PenguinLifeDeviceControlCard(
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeDeviceControlCardViewModel = hiltViewModel(),
) {
    val phases by viewModel.phases.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge),
            horizontalArrangement = Arrangement.spacedBy(Tokens.QuickGridSpacing),
        ) {
            viewModel.devices.forEach { device ->
                DeviceControlCell(
                    device = device,
                    phase = phases[device.goodsId] ?: PenguinLifeDevicePhase.Idle,
                    modifier = Modifier.weight(1f),
                    onTap = { viewModel.onDeviceTap(device) },
                )
            }
        }
    }
}

@Composable
private fun DeviceControlCell(
    device: PenguinLifeDevice,
    phase: PenguinLifeDevicePhase,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
) {
    val cellShape = MaterialTheme.shapes.small
    val clickable =
        when (phase) {
            PenguinLifeDevicePhase.Idle, PenguinLifeDevicePhase.Running -> onTap
            PenguinLifeDevicePhase.Starting, PenguinLifeDevicePhase.Stopping -> null
        }
    val containerColor =
        if (clickable == null) {
            quickCellContainerColor().copy(alpha = DISABLED_CONTAINER_ALPHA)
        } else {
            quickCellContainerColor()
        }
    Box(
        modifier =
            modifier
                .clip(cellShape)
                .then(
                    if (clickable != null) {
                        Modifier.clickable(onClick = clickable)
                    } else {
                        Modifier
                    },
                ).background(color = containerColor, shape = cellShape)
                .semantics {
                    contentDescription = cellA11yText(device = device, phase = phase)
                },
    ) {
        if (phase == PenguinLifeDevicePhase.Running) {
            Box(modifier = Modifier.matchParentSize()) {
                FlashShimmerBlock()
            }
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CellIcon(phase = phase)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = cellLabel(device = device, phase = phase),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun CellIcon(phase: PenguinLifeDevicePhase) {
    when (phase) {
        PenguinLifeDevicePhase.Starting -> {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp,
            )
        }

        PenguinLifeDevicePhase.Stopping -> {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = 2.dp,
            )
        }

        PenguinLifeDevicePhase.Running -> {
            Icon(
                painter = painterResource(R.drawable.ic_device_opacity),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }

        PenguinLifeDevicePhase.Idle -> {
            Icon(
                painter = painterResource(R.drawable.ic_device_water_drop),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun cellLabel(
    device: PenguinLifeDevice,
    phase: PenguinLifeDevicePhase,
): String =
    when (phase) {
        PenguinLifeDevicePhase.Idle -> device.name
        PenguinLifeDevicePhase.Starting -> LABEL_STARTING
        PenguinLifeDevicePhase.Running -> LABEL_RUNNING
        PenguinLifeDevicePhase.Stopping -> LABEL_STOPPING
    }

private fun cellA11yText(
    device: PenguinLifeDevice,
    phase: PenguinLifeDevicePhase,
): String =
    when (phase) {
        PenguinLifeDevicePhase.Idle -> device.name
        else -> "${device.name}，${cellLabel(device = device, phase = phase)}"
    }

/** 格子容器色：比卡片高一档（浅 surfaceContainerLow，深 surfaceContainerHigh）。 */
@Composable
private fun quickCellContainerColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < DARK_CELL_LUMINANCE_THRESHOLD) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
