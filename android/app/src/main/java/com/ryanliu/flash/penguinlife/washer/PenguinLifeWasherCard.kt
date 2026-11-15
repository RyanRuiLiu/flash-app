package com.ryanliu.flash.penguinlife.washer

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.penguinlife.PenguinLifeMetricColumn
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.theme.Tokens
import kotlinx.coroutines.delay

private const val CARD_TICK_MS = 1_000L

/** 首页洗衣机卡：设备状态 metric 行（余额卡同款列），刷新由主页编排。 */
@Composable
internal fun PenguinLifeWasherCard(
    modifier: Modifier = Modifier,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
    viewModel: PenguinLifeWasherCardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.cardState.collectAsStateWithLifecycle()
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            nowEpochMs = System.currentTimeMillis()
            delay(CARD_TICK_MS)
        }
    }

    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge),
            verticalAlignment = Alignment.Top,
        ) {
            viewModel.devices.forEach { device ->
                val state =
                    penguinLifeWasherCardState(
                        entry = uiState.entries[device.goodsId],
                        runningOrder = uiState.runningOrders[device.goodsId],
                        isLoggedIn = uiState.isLoggedIn,
                        nowEpochMs = nowEpochMs,
                    )
                WasherStatusColumn(
                    device = device,
                    valueText = state.valueText,
                    isLoading = uiState.isLoading,
                    // 加载/刷新中禁用点击：避免以旧数据触发动作（对齐旧版 showValueLoading 门槛）。
                    onClick =
                        if (uiState.isLoading) {
                            null
                        } else {
                            when (val action = state.action) {
                                PenguinLifeWasherCardAction.OpenDevice -> {
                                    {
                                        onOpenDevice(device.goodsId, device.name)
                                    }
                                }

                                is PenguinLifeWasherCardAction.Message -> {
                                    {
                                        Toast
                                            .makeText(context, action.text, Toast.LENGTH_SHORT)
                                            .show()
                                    }
                                }

                                PenguinLifeWasherCardAction.None -> {
                                    null
                                }
                            }
                        },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun WasherStatusColumn(
    device: PenguinLifeWasherPreset,
    valueText: String,
    isLoading: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    PenguinLifeMetricColumn(
        modifier =
            modifier
                .padding(horizontal = Tokens.MetricColumnHorizontalPadding)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            interactionSource = interactionSource,
                            indication = ripple(),
                            role = Role.Button,
                            onClick = onClick,
                        )
                    } else {
                        Modifier
                    },
                ),
        label = device.name,
        value = valueText,
        isLoading = isLoading,
        valueTextStyle = MaterialTheme.typography.titleMedium,
        valueColor = MaterialTheme.colorScheme.onSurface,
    )
}
