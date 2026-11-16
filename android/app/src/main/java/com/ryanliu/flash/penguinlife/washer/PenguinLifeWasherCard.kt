package com.ryanliu.flash.penguinlife.washer

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashMetricColumn
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import kotlinx.coroutines.delay

private const val CARD_TICK_MS = 1_000L

/** 列点击动作映射；加载/刷新中返回 null（避免以过期数据触发动作）。 */
private fun cardClickAction(
    isLoading: Boolean,
    action: PenguinLifeWasherCardAction,
    device: PenguinLifeWasherPreset,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
    viewModel: PenguinLifeWasherCardViewModel,
): (() -> Unit)? =
    if (isLoading) {
        null
    } else {
        when (action) {
            PenguinLifeWasherCardAction.OpenDevice -> {
                {
                    onOpenDevice(device.goodsId, device.name)
                }
            }

            PenguinLifeWasherCardAction.Retry -> {
                {
                    viewModel.refreshOnEntry()
                }
            }

            is PenguinLifeWasherCardAction.Message -> {
                {
                    viewModel.showMessage(action.text)
                }
            }

            PenguinLifeWasherCardAction.None -> {
                null
            }
        }
    }

/** 首页洗衣机卡：设备状态 metric 行（余额卡同款列），刷新由主页编排。 */
@Composable
internal fun PenguinLifeWasherCard(
    modifier: Modifier = Modifier,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
    viewModel: PenguinLifeWasherCardViewModel = hiltViewModel(),
) {
    val uiState by viewModel.cardState.collectAsStateWithLifecycle()
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    FlashToastEffect(messages = viewModel.messages)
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
                FlashMetricColumn(
                    modifier = Modifier.weight(1f),
                    label = device.name,
                    value = state.valueText,
                    isLoading = uiState.isLoading,
                    valueColor =
                        if (state.action is PenguinLifeWasherCardAction.Retry) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    onClick =
                        cardClickAction(
                            isLoading = uiState.isLoading,
                            action = state.action,
                            device = device,
                            onOpenDevice = onOpenDevice,
                            viewModel = viewModel,
                        ),
                )
            }
        }
    }
}
