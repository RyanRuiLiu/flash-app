@file:Suppress("TooManyFunctions")

package com.ryanliu.flash.penguinlife.washer

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.R
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.data.LABEL_IDLE
import com.ryanliu.flash.penguinlife.data.LABEL_IN_USE
import com.ryanliu.flash.penguinlife.data.LABEL_RESERVED
import com.ryanliu.flash.penguinlife.data.penguinLifeDeviceStatusLabel
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherAttachItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSku
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherScreen")

private const val PAGE_TITLE = "洗衣机"

private const val ATTACH_SECTION_TITLE = "附加商品"

/** 忙碌相位禁用行的内容透明度；取 Material 3 官方 disabled 状态规范值（内容 38% 不透明度，m3.material.io State layers）。 */
private const val DISABLED_ROW_ALPHA = 0.38f

/** 洗衣机选程序页：设备、洗衣类型、附加商品分区与底部主按钮。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PenguinLifeWasherScreen(
    goodsId: String,
    deviceName: String,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeWasherViewModel = hiltViewModel(),
) {
    val activity = LocalActivity.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FlashToastEffect(messages = viewModel.messages)
    LaunchedEffect(goodsId) {
        viewModel.start(goodsId, deviceName)
    }
    // 协调器状态跨导航存留：残留**另一台**设备的状态按未加载处理（空 goodsId 是失败态，不按 stale）。
    val stale = uiState.goodsId.isNotEmpty() && uiState.goodsId != goodsId
    val primaryAction = penguinLifeWasherPrimaryAction(uiState)
    Scaffold(
        modifier = modifier,
        topBar = {
            WasherTopBar(
                title = PAGE_TITLE,
                onNavigateBack = onNavigateBack,
            )
        },
        bottomBar = {
            WasherPrimaryButtonBar(
                label = primaryAction.label.takeIf { !stale },
                enabled = primaryAction.enabled,
                loading = primaryAction.loading,
                onClick = {
                    primaryAction.action?.let { action ->
                        viewModel.onAction(action, activity)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .padding(innerPadding)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
        ) {
            WasherScreenContent(
                uiState = uiState,
                stale = stale,
                onAction = { action ->
                    viewModel.onAction(action, activity)
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WasherTopBar(
    title: String,
    onNavigateBack: () -> Unit,
) {
    TopAppBar(
        title = { Text(text = title) },
        navigationIcon = {
            IconButton(onClick = onNavigateBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.navigate_back),
                )
            }
        },
    )
}

@Composable
private fun WasherPrimaryButtonBar(
    label: String?,
    enabled: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    if (label == null) {
        return
    }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(
                    horizontal = Tokens.SpacingLarge,
                    vertical = Tokens.SpacingMedium,
                ),
    ) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            // 转圈槽位恒定占位：loading 增减不改变文字位置（避免按钮内容重居中位移）。
            Text(text = label)
            Spacer(modifier = Modifier.width(Tokens.SpacingTiny))
            Box(
                modifier = Modifier.size(Tokens.ButtonProgressSize),
                contentAlignment = Alignment.Center,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(Tokens.ButtonProgressSize),
                        strokeWidth = Tokens.ButtonProgressStroke,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun WasherScreenContent(
    uiState: PenguinLifeWasherUiState,
    stale: Boolean,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    when {
        stale || uiState.phase == PenguinLifeWasherPhase.Loading -> {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = Tokens.SpacingLarge),
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
            }
        }

        uiState.device == null -> {
            val message = uiState.errorMessage ?: "设备信息加载失败"
            LaunchedEffect(message) {
                OperationTrace.event(log, "user-message", "process", null, "{}", message)
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier =
                    Modifier.padding(
                        horizontal = Tokens.SpacingLarge,
                        vertical = Tokens.SpacingMedium,
                    ),
            )
        }

        else -> {
            WasherFormContent(
                uiState = uiState,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun WasherFormContent(
    uiState: PenguinLifeWasherUiState,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    // 忙碌相位（取价/建单/支付）整页禁点：行内可点元素全部失效，按钮已是禁用态。
    val interactive = uiState.busyLabel == null
    val skus = uiState.skus
    val attachGroups =
        uiState.attachItems.groupBy { item ->
            item.categoryCode ?: item.categoryName ?: ATTACH_SECTION_TITLE
        }
    Column(modifier = Modifier.fillMaxWidth()) {
        WasherDeviceSection(uiState = uiState)
        HorizontalDivider()
        if (skus.isNotEmpty()) {
            WasherSkuSection(
                skus = skus,
                selectedSkuId = uiState.selectedSkuId,
                enabled = interactive,
                onAction = onAction,
            )
            HorizontalDivider()
        }
        val selectedSku = skus.firstOrNull { sku -> sku.skuId == uiState.selectedSkuId }
        if ((selectedSku?.attach ?: 0) != 0 && attachGroups.isNotEmpty()) {
            WasherAttachSection(
                groups = attachGroups,
                selectedSkuIds = uiState.selectedAttachSkuIds,
                enabled = interactive,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun WasherDeviceSection(uiState: PenguinLifeWasherUiState) {
    Section(title = "设备") {
        ListItem(
            headlineContent = {
                Text(text = uiState.deviceName.ifBlank { "洗衣机" })
            },
            supportingContent = {
                Column {
                    val statusLabel = penguinLifeDeviceStatusLabel(uiState.device?.deviceErrorCode)
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = deviceStatusColor(statusLabel),
                    )
                    if (uiState.announcement.isNotBlank()) {
                        Text(
                            text = uiState.announcement,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        )
    }
}

/** 设备状态色：可用/占用为中性色，故障族（超时/未绑定/已停用/离线/故障/异常）用警示色。 */
@Composable
private fun deviceStatusColor(statusLabel: String): Color =
    when (statusLabel) {
        LABEL_IDLE, LABEL_IN_USE, LABEL_RESERVED -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.error
    }

@Composable
private fun Section(
    title: String,
    content: @Composable () -> Unit,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier.padding(
                horizontal = Tokens.SpacingLarge,
                vertical = Tokens.SpacingXSmall,
            ),
    )
    content()
}

@Composable
private fun WasherSkuSection(
    skus: List<PenguinLifeWasherSku>,
    selectedSkuId: String?,
    enabled: Boolean,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    Section(title = "洗衣类型") {
        skus.forEach { sku ->
            WasherSkuRow(
                sku = sku,
                selected = selectedSkuId == sku.skuId,
                enabled = enabled,
                onSelect = { onAction(PenguinLifeWasherAction.SelectSku(sku.skuId)) },
            )
        }
    }
}

/** 洗衣程序行：名称/副标题 + 行尾价格 + 行尾单选框（Material 单选列表惯例）；不可选整行置灰。 */
@Composable
private fun WasherSkuRow(
    sku: PenguinLifeWasherSku,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val subtitle =
        listOfNotNull(
            sku.unit?.takeIf { it.isNotBlank() }?.let { minutes -> "约${minutes}分钟" },
            sku.feature?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    val contentColor =
        if (sku.scanAvailable) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = Tokens.ListRowMinHeight)
                .semantics { this.selected = selected }
                .clickable(enabled = enabled && sku.scanAvailable, onClick = onSelect)
                .padding(horizontal = Tokens.SpacingLarge)
                .alpha(if (enabled) 1f else DISABLED_ROW_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sku.name.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = contentColor,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val priceText =
            sku.discountPrice?.takeIf { it.isNotBlank() }
                ?: sku.price?.takeIf { it.isNotBlank() }
        Text(
            text = priceText?.let { "¥$it" } ?: "¥",
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            modifier = Modifier.padding(end = Tokens.SpacingXSmall),
        )
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun WasherAttachSection(
    groups: Map<String, List<PenguinLifeWasherAttachItem>>,
    selectedSkuIds: Set<String>,
    enabled: Boolean,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    Section(title = ATTACH_SECTION_TITLE) {
        groups.forEach { (_, items) ->
            val selected = items.firstOrNull { item -> item.skuId in selectedSkuIds }
            val onePortion =
                items.firstOrNull { item -> item.copies == 1 }
                    ?: items.minByOrNull { item -> item.copies }
                    ?: return@forEach
            val display = selected ?: onePortion
            val title =
                items.firstOrNull()?.categoryName?.takeIf { it.isNotBlank() }
                    ?: ATTACH_SECTION_TITLE
            // 行结构与洗衣类型行一致（同高、同内边距），仅行尾选择控件换成 Checkbox。
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = Tokens.ListRowMinHeight)
                        .clickable(enabled = enabled) {
                            onAction(
                                PenguinLifeWasherAction.ToggleAttach(
                                    selected?.skuId ?: onePortion.skuId,
                                ),
                            )
                        }.padding(horizontal = Tokens.SpacingLarge)
                        .alpha(if (enabled) 1f else DISABLED_ROW_ALPHA),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.bodyLarge)
                    display.description?.takeIf { it.isNotBlank() }?.let { description ->
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "¥${display.price.orEmpty()} / 份",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(end = Tokens.SpacingXSmall),
                )
                Checkbox(checked = selected != null, onCheckedChange = null)
            }
        }
    }
}
