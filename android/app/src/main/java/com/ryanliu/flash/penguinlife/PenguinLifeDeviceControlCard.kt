package com.ryanliu.flash.penguinlife

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.data.PenguinLifeDevice
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashQuickCell
import com.ryanliu.flash.ui.component.FlashShimmerBlock
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens

private const val LABEL_STARTING = "解锁中"
private const val LABEL_RUNNING = "点击结算"
private const val LABEL_STOPPING = "结算中"
private const val LABEL_SCAN = "扫一扫"

/** 设备控制卡：扫一扫格 + 个人设备格，点击开停出水。 */
@Composable
fun PenguinLifeDeviceControlCard(
    onNavigateToScan: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeDeviceControlCardViewModel = hiltViewModel(),
) {
    val phases by viewModel.phases.collectAsStateWithLifecycle()
    val scannedDevice by viewModel.scannedDevice.collectAsStateWithLifecycle()
    FlashToastEffect(viewModel.messages)

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge),
            horizontalArrangement = Arrangement.spacedBy(Tokens.QuickGridSpacing),
        ) {
            // 第一格：扫一扫入口；扫码放行的设备出水中时切为该设备相位，结算后自动恢复。
            val scanned = scannedDevice
            val scannedPhase = scanned?.let { phases[it.goodsId] }
            if (scanned == null || scannedPhase == null ||
                scannedPhase == PenguinLifeDevicePhase.Idle
            ) {
                ScanCell(
                    modifier = Modifier.weight(1f),
                    onClick = onNavigateToScan,
                )
            } else {
                DeviceControlCell(
                    device = scanned,
                    phase = scannedPhase,
                    modifier = Modifier.weight(1f),
                    onTap = { viewModel.onDeviceTap(scanned) },
                )
            }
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

/** 扫一扫格：入口图标，点击进扫码页。 */
@Composable
private fun ScanCell(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FlashQuickCell(
        modifier = modifier,
        onClick = onClick,
        contentDescription = LABEL_SCAN,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_device_qr_scan),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Tokens.QuickCellIconSize),
        )
        Spacer(modifier = Modifier.height(Tokens.SpacingTiny))
        Text(
            text = LABEL_SCAN,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun DeviceControlCell(
    device: PenguinLifeDevice,
    phase: PenguinLifeDevicePhase,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
) {
    val clickable =
        when (phase) {
            PenguinLifeDevicePhase.Idle, PenguinLifeDevicePhase.Running -> onTap
            PenguinLifeDevicePhase.Starting, PenguinLifeDevicePhase.Stopping -> null
        }
    FlashQuickCell(
        modifier = modifier,
        enabled = clickable != null,
        onClick = clickable,
        contentDescription = cellA11yText(device = device, phase = phase),
        overlay = {
            if (phase == PenguinLifeDevicePhase.Running) {
                FlashShimmerBlock()
            }
        },
    ) {
        CellIcon(phase = phase)
        Spacer(modifier = Modifier.height(Tokens.SpacingTiny))
        Text(
            text = cellLabel(device = device, phase = phase),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CellIcon(phase: PenguinLifeDevicePhase) {
    when (phase) {
        PenguinLifeDevicePhase.Starting -> {
            CircularProgressIndicator(
                modifier = Modifier.size(Tokens.QuickCellIconSize),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = Tokens.QuickCellProgressStroke,
            )
        }

        PenguinLifeDevicePhase.Stopping -> {
            CircularProgressIndicator(
                modifier = Modifier.size(Tokens.QuickCellIconSize),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                strokeWidth = Tokens.QuickCellProgressStroke,
            )
        }

        PenguinLifeDevicePhase.Running -> {
            Icon(
                painter = painterResource(R.drawable.ic_device_opacity),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(Tokens.QuickCellIconSize),
            )
        }

        PenguinLifeDevicePhase.Idle -> {
            Icon(
                painter = painterResource(R.drawable.ic_device_water_drop),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(Tokens.QuickCellIconSize),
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
