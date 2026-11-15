package com.ryanliu.flash.penguinlife.washer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashQuickCell
import com.ryanliu.flash.ui.component.FlashShimmerBlock
import com.ryanliu.flash.ui.theme.Tokens

private const val LABEL_RUNNING = "洗衣中"

/** 首页洗衣机卡：三台预设设备格，使用中显示「洗衣中」，点击进选程序页。 */
@Composable
fun PenguinLifeWasherCard(
    modifier: Modifier = Modifier,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
    viewModel: PenguinLifeWasherCardViewModel = hiltViewModel(),
) {
    val phases by viewModel.phases.collectAsStateWithLifecycle()
    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge),
            horizontalArrangement = Arrangement.spacedBy(Tokens.QuickGridSpacing),
        ) {
            viewModel.devices.forEach { device ->
                WasherCardCell(
                    device = device,
                    phase = phases[device.goodsId] ?: PenguinLifeWasherCardPhase.Idle,
                    modifier = Modifier.weight(1f),
                    onOpenDevice = onOpenDevice,
                )
            }
        }
    }
}

@Composable
private fun WasherCardCell(
    device: com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset,
    phase: PenguinLifeWasherCardPhase,
    modifier: Modifier = Modifier,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
) {
    val isRunning = phase == PenguinLifeWasherCardPhase.Running
    FlashQuickCell(
        modifier = modifier,
        onClick = { onOpenDevice(device.goodsId, device.name) },
        contentDescription = if (isRunning) "${device.name}，$LABEL_RUNNING" else device.name,
        overlay = {
            if (isRunning) {
                FlashShimmerBlock()
            }
        },
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_device_washer),
            contentDescription = null,
            tint =
                if (isRunning) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier = Modifier.size(Tokens.QuickCellIconSize),
        )
        Spacer(modifier = Modifier.height(Tokens.SpacingTiny))
        Text(
            text = if (isRunning) LABEL_RUNNING else device.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
