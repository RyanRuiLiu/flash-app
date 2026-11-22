package com.ryanliu.flash.shower.settings

import android.content.ClipData
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** 密码输入框相对学号输入框的宽度权重（6 位密码窄于 11 位学号）。 */
private const val PASSWORD_FIELD_WEIGHT = 0.8f

/**
 * 浴室状态设置分区：API Key 登录（已登录一行 + 退出登录，输入内容保留）+ 账密组（可增删），
 * 添加账号与保存在同一行。
 */
@Composable
fun ShowerSettingsSection(
    modifier: Modifier = Modifier,
    viewModel: ShowerSettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FlashToastEffect(messages = viewModel.messages)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "浴室状态",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier =
                Modifier.padding(
                    horizontal = Tokens.SpacingLarge,
                    vertical = Tokens.SpacingXSmall,
                ),
        )
        if (uiState.isLoggedIn) {
            ShowerApiKeyRow(
                savedApikey = uiState.savedApikey,
                onAction = viewModel::onAction,
                onCopy = { viewModel.showMessage("已复制") },
            )
        } else {
            ShowerApiKeyField(
                uiState = uiState,
                onAction = viewModel::onAction,
            )
        }
        ShowerHoldApiKeyField(
            value = uiState.holdApiKeyInput,
            onValueChange = { viewModel.onAction(ShowerSettingsAction.HoldApiKeyChange(it)) },
            onSave = { viewModel.onAction(ShowerSettingsAction.SaveHoldApiKey) },
        )
        // 长按拖拽排序：拖动行浮起跟手，松手按落位重排（列表顺序即分配优先级）。
        ShowerPairRows(
            pairs = uiState.pairInputs,
            onReorder = { from, to ->
                viewModel.onAction(ShowerSettingsAction.ReorderPair(from, to))
            },
            onAction = viewModel::onAction,
        )
        ShowerPairActionsRow(
            uiState = uiState,
            onAction = viewModel::onAction,
        )
        HorizontalDivider()
    }
}

/** 已登录态：API Key 行（点击复制）+ 退出登录；退出仅清除已保存 API Key。 */
@Composable
private fun ShowerApiKeyRow(
    savedApikey: String,
    onAction: (ShowerSettingsAction) -> Unit,
    onCopy: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    ListItem(
        headlineContent = { Text(text = "API Key") },
        supportingContent = {
            Text(
                text = savedApikey,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            OutlinedButton(onClick = { onAction(ShowerSettingsAction.Logout) }) {
                Text(text = "退出登录")
            }
        },
        modifier =
            Modifier.clickable(enabled = savedApikey.isNotBlank()) {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("apikey", savedApikey)))
                }
                onCopy()
            },
    )
}

/** 未登录态：API Key 输入框 + 行尾登录（保存即登录）。 */
@Composable
private fun ShowerApiKeyField(
    uiState: ShowerSettingsUiState,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    OutlinedTextField(
        value = uiState.apikeyInput,
        onValueChange = { onAction(ShowerSettingsAction.ApikeyChange(it)) },
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
        label = { Text(text = "API Key") },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Next,
            ),
        trailingIcon = {
            TextButton(
                onClick = { onAction(ShowerSettingsAction.Login) },
                enabled = uiState.apikeyInput.isNotBlank(),
            ) {
                Text(text = "登录")
            }
        },
    )
}

/** 账密行组：长按拖拽排序编排（拖动行浮起跟手，换位时邻行平滑让位）。 */
@Composable
private fun ShowerPairRows(
    pairs: List<ShowerPairInput>,
    onReorder: (Int, Int) -> Unit,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    var rowHeightPx by remember { mutableStateOf(0f) }
    val haptics = LocalHapticFeedback.current
    val currentPairs by rememberUpdatedState(pairs)

    /** 换位让位动画：新槽位行从旧槽位位移弹回零（标准 spring）。 */
    val displacement = remember { mutableStateMapOf<Int, Animatable<Float, AnimationVector1D>>() }
    val scope = rememberCoroutineScope()

    fun shiftNeighbors(
        from: Int,
        to: Int,
    ) {
        // 被让位行旧视觉位置 = 新槽位 ± 一行高：从该位移弹回零。
        val step = if (from < to) rowHeightPx else -rowHeightPx
        val range = if (from < to) (from + 1)..to else to until from
        for (i in range) {
            val anim = displacement.getOrPut(i) { Animatable(step) }
            scope.launch {
                anim.snapTo(step)
                anim.animateTo(0f)
                if (anim.value == 0f) {
                    displacement.remove(i)
                }
            }
        }
    }

    pairs.forEachIndexed { index, pair ->
        ShowerPairRow(
            index = index,
            pair = pair,
            isDragging = draggingIndex == index,
            dragOffsetY = if (draggingIndex == index) dragOffsetY else 0f,
            displacementY = displacement[index]?.value ?: 0f,
            onDragStart = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                draggingIndex = index
                dragOffsetY = 0f
            },
            onDrag = { dragAmount ->
                val from = draggingIndex
                if (from == null || rowHeightPx <= 0f) {
                    return@ShowerPairRow
                }
                dragOffsetY += dragAmount
                // 拖过半行即换位；换位时邻行平滑让位。
                val steps = (dragOffsetY / rowHeightPx).roundToInt()
                if (steps != 0) {
                    val target = (from + steps).coerceIn(0, currentPairs.lastIndex)
                    if (target != from) {
                        shiftNeighbors(from, target)
                        onReorder(from, target)
                        draggingIndex = target
                        dragOffsetY -= steps * rowHeightPx
                    }
                }
            },
            onDragEnd = {
                draggingIndex = null
                dragOffsetY = 0f
            },
            onRowMeasured = { rowHeightPx = it },
            onAction = onAction,
        )
    }
}

/** 账密行：拖拽把手 + 学号 + 密码 + 删除；长按左侧把手拖动排序。 */
@Composable
private fun ShowerPairRow(
    index: Int,
    pair: ShowerPairInput,
    isDragging: Boolean,
    dragOffsetY: Float,
    displacementY: Float,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onRowMeasured: (Float) -> Unit,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .onSizeChanged { size -> onRowMeasured(size.height.toFloat()) }
                .zIndex(if (isDragging) 1f else 0f)
                .graphicsLayer {
                    translationY =
                        if (isDragging) {
                            dragOffsetY
                        } else {
                            displacementY
                        }
                    shadowElevation = if (isDragging) 8.dp.toPx() else 0f
                }.background(
                    color =
                        if (isDragging) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            Color.Transparent
                        },
                ).padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.SpacingXSmall),
    ) {
        ShowerPairDragHandle(
            onDragStart = onDragStart,
            onDrag = onDrag,
            onDragEnd = onDragEnd,
        )
        OutlinedTextField(
            value = pair.studentId,
            onValueChange = { onAction(ShowerSettingsAction.StudentIdChange(index, it)) },
            modifier = Modifier.weight(1f),
            label = { Text(text = "学号") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
        )
        OutlinedTextField(
            value = pair.password,
            onValueChange = { onAction(ShowerSettingsAction.PasswordChange(index, it)) },
            modifier = Modifier.weight(PASSWORD_FIELD_WEIGHT),
            label = { Text(text = "密码") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
        )
        ShowerPairRemoveButton(onClick = { onAction(ShowerSettingsAction.RemovePair(index)) })
    }
}

/** 删除该账密行。 */
@Composable
private fun ShowerPairRemoveButton(onClick: () -> Unit) {
    Icon(
        imageVector = Icons.Filled.Delete,
        contentDescription = "删除该账号",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** 拖拽把手：长按把手进入拖拽排序。 */
@Composable
private fun ShowerPairDragHandle(
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    Icon(
        imageVector = Icons.Filled.Menu,
        contentDescription = "长按拖动调整顺序",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            Modifier.showerPairDragGesture(
                onDragStart = onDragStart,
                onDrag = onDrag,
                onDragEnd = onDragEnd,
            ),
    )
}

/** 延长服务密钥输入：独立保存（hold 端点专用凭据，与常规 API Key 分离）。 */
@Composable
private fun ShowerHoldApiKeyField(
    value: String,
    onValueChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
        label = { Text(text = "延长服务密钥") },
        supportingText = { Text(text = "浴室卡片长按切换今晚延长服务") },
        singleLine = true,
        trailingIcon = {
            TextButton(onClick = onSave, enabled = value.isNotBlank()) {
                Text(text = "保存")
            }
        },
    )
}

/** 添加账号与保存在同一行：等宽双按钮。 */
@Composable
private fun ShowerPairActionsRow(
    uiState: ShowerSettingsUiState,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
        horizontalArrangement = Arrangement.spacedBy(Tokens.SpacingMedium),
    ) {
        OutlinedButton(
            onClick = { onAction(ShowerSettingsAction.AddPair) },
            modifier = Modifier.weight(1f),
        ) {
            Text(text = "添加账号")
        }
        Button(
            onClick = { onAction(ShowerSettingsAction.SaveCredentials) },
            enabled = uiState.canSave,
            modifier = Modifier.weight(1f),
        ) {
            Text(text = if (uiState.isSaving) "保存中…" else "保存")
        }
    }
}

/** 长按拖拽手势：androidx 官方 after-long-press 探测，拖动量以 Y 轴回调。 */
private fun Modifier.showerPairDragGesture(
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
): Modifier =
    pointerInput(Unit) {
        detectDragGesturesAfterLongPress(
            onDragStart = { onDragStart() },
            onDrag = { change, dragAmount ->
                change.consume()
                onDrag(dragAmount.y)
            },
            onDragEnd = { onDragEnd() },
            onDragCancel = { onDragEnd() },
        )
    }
