package com.ryanliu.flash.penguinlife.washer

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.data.PenguinLifeWasherStatusEntry
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherPreset
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherRunningOrder
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.component.FlashMetricColumn
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherCard")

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
    // 当前时间只写入 State 对象；仅存在倒计时的列读取它，避免整卡按秒重组。
    val nowEpochMsState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    FlashToastEffect(messages = viewModel.messages)
    val faultMessages =
        uiState.devices.mapNotNull { device ->
            uiState.runningOrders[device.goodsId]?.faultText
        }
    LaunchedEffect(faultMessages) {
        faultMessages.forEach { message ->
            OperationTrace.event(log, "user-message", "process", null, "{}", message)
        }
    }
    val hasRunningCountdown =
        uiState.runningOrders.values.any { order -> order.completeTimeEpochMs != null }
    LaunchedEffect(hasRunningCountdown) {
        if (!hasRunningCountdown) {
            return@LaunchedEffect
        }
        while (true) {
            nowEpochMsState.longValue = System.currentTimeMillis()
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
            uiState.devices.forEach { device ->
                PenguinLifeWasherMetricColumn(
                    modifier = Modifier.weight(1f),
                    device = device,
                    entry = uiState.entries[device.goodsId],
                    runningOrder = uiState.runningOrders[device.goodsId],
                    isLoggedIn = uiState.isLoggedIn,
                    isLoading = uiState.isLoading,
                    nowEpochMsState = nowEpochMsState,
                    onOpenDevice = onOpenDevice,
                    viewModel = viewModel,
                )
            }
        }
    }
}

/** 单个洗衣机指标列：仅运行中且含完成时间的订单在组合期读取当前时间。 */
@Composable
private fun PenguinLifeWasherMetricColumn(
    device: PenguinLifeWasherPreset,
    entry: PenguinLifeWasherStatusEntry?,
    runningOrder: PenguinLifeWasherRunningOrder?,
    isLoggedIn: Boolean,
    isLoading: Boolean,
    nowEpochMsState: LongState,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
    viewModel: PenguinLifeWasherCardViewModel,
    modifier: Modifier = Modifier,
) {
    val nowEpochMs =
        if (runningOrder?.completeTimeEpochMs != null) nowEpochMsState.longValue else 0L
    val state =
        penguinLifeWasherCardState(
            entry = entry,
            runningOrder = runningOrder,
            isLoggedIn = isLoggedIn,
            nowEpochMs = nowEpochMs,
        )
    FlashMetricColumn(
        // 独立图层隔离每秒倒计时文本重绘，避免触发根节点整屏重录。
        modifier = modifier.graphicsLayer(),
        label = device.name,
        value = state.valueText,
        isLoading = isLoading,
        onClick =
            cardClickAction(
                isLoading = isLoading,
                action = state.action,
                device = device,
                onOpenDevice = onOpenDevice,
                viewModel = viewModel,
            ),
    )
}
