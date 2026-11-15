@file:Suppress("TooManyFunctions")

package com.ryanliu.flash.penguinlife.washer

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.data.penguinLifeDeviceStatusLabel
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherAttachItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSku
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.flashSwitchColors

private const val PAGE_TITLE = "洗衣机"

/** 行首选中指示器直径与指示器-内容间距；未选行预留同宽空位。 */
private const val SELECTION_INDICATOR_SIZE_DP = 24
private const val SELECTION_INDICATOR_GAP_DP = 8

/** 洗衣机选程序页：设备、待支付订单、洗衣类型、附加商品分区与底部主按钮。 */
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
    LaunchedEffect(goodsId) {
        viewModel.start(goodsId, deviceName)
    }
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
                primaryAction = primaryAction,
                onAction = { action ->
                    viewModel.onAction(action, activity)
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
    primaryAction: PenguinLifeWasherPrimaryAction,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    if (primaryAction.label == null) {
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
            onClick = {
                primaryAction.action?.let { action -> onAction(action) }
            },
            enabled = primaryAction.enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = primaryAction.label)
        }
    }
}

@Composable
private fun WasherScreenContent(
    uiState: PenguinLifeWasherUiState,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    when {
        uiState.phase == PenguinLifeWasherPhase.Loading -> {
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
            Text(
                text = uiState.errorMessage ?: "洗衣机",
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
    val skus = uiState.skus
    val attachGroups =
        uiState.attachItems.groupBy { item ->
            item.categoryCode ?: item.categoryName ?: "附加商品"
        }
    Column(modifier = Modifier.fillMaxWidth()) {
        WasherDeviceSection(uiState = uiState)
        HorizontalDivider()
        if (uiState.pendingOrders.isNotEmpty() || uiState.pendingOrdersError != null) {
            WasherPendingOrdersSection(uiState = uiState, onAction = onAction)
            HorizontalDivider()
        }
        if (skus.isNotEmpty()) {
            WasherSkuSection(
                skus = skus,
                selectedSkuId = uiState.selectedSkuId,
                onAction = onAction,
            )
            HorizontalDivider()
        }
        val selectedSku = skus.firstOrNull { sku -> sku.skuId == uiState.selectedSkuId }
        if (selectedSku?.attach != 0 && attachGroups.isNotEmpty()) {
            WasherAttachSection(
                groups = attachGroups,
                selectedSkuIds = uiState.selectedAttachSkuIds,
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
                val statusLabel = penguinLifeDeviceStatusLabel(uiState.device?.deviceErrorCode)
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = deviceStatusColor(statusLabel),
                )
            },
        )
        uiState.statusMessage?.let { message ->
            WasherMessageRow(text = message, isError = false)
        }
        uiState.errorMessage?.let { message ->
            WasherMessageRow(text = message, isError = true)
        }
    }
}

/** 设备状态色：可用/占用为中性色，故障族（超时/未绑定/已停用/离线/故障/异常）用警示色。 */
@Composable
private fun deviceStatusColor(statusLabel: String): Color =
    when (statusLabel) {
        "空闲", "使用中", "已预约" -> MaterialTheme.colorScheme.onSurfaceVariant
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
private fun WasherMessageRow(
    text: String,
    isError: Boolean,
) {
    ListItem(
        headlineContent = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
        },
    )
}

@Composable
private fun WasherPendingOrdersSection(
    uiState: PenguinLifeWasherUiState,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    Section(title = "待支付订单") {
        uiState.pendingOrdersError?.let { error ->
            WasherMessageRow(text = error, isError = true)
        }
        uiState.pendingOrders.forEach { order ->
            ListItem(
                headlineContent = {
                    Column {
                        Text(text = order.machineName ?: order.machineFunctionName ?: "洗衣机")
                        order.machineFunctionName?.takeIf { it.isNotBlank() }?.let { name ->
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                trailingContent = {
                    Column(horizontalAlignment = Alignment.End) {
                        OutlinedButton(
                            onClick = {
                                onAction(
                                    PenguinLifeWasherAction.ContinuePendingOrder(order.orderId),
                                )
                            },
                        ) {
                            Text(text = "继续支付")
                        }
                        OutlinedButton(
                            onClick = {
                                onAction(
                                    PenguinLifeWasherAction.CancelPendingOrder(order.orderId),
                                )
                            },
                        ) {
                            Text(text = "取消订单")
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun WasherSkuSection(
    skus: List<PenguinLifeWasherSku>,
    selectedSkuId: String?,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    Section(title = "洗衣类型") {
        skus.forEach { sku ->
            WasherSkuRow(
                sku = sku,
                selected = selectedSkuId == sku.skuId,
                onSelect = { onAction(PenguinLifeWasherAction.SelectSku(sku.skuId)) },
            )
        }
    }
}

/** 洗衣程序行：行首选中对勾（未选预留等宽空位）+ 名称/副标题 + 行尾价格；不可选整行置灰。 */
@Composable
private fun WasherSkuRow(
    sku: PenguinLifeWasherSku,
    selected: Boolean,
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
                .clickable(enabled = sku.scanAvailable, onClick = onSelect)
                .padding(horizontal = Tokens.SpacingLarge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(SELECTION_INDICATOR_SIZE_DP.dp),
            )
            Spacer(modifier = Modifier.width(SELECTION_INDICATOR_GAP_DP.dp))
        } else {
            Spacer(
                modifier =
                    Modifier.width(
                        (SELECTION_INDICATOR_SIZE_DP + SELECTION_INDICATOR_GAP_DP).dp,
                    ),
            )
        }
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
        Text(
            text = "¥${sku.discountPrice ?: sku.price.orEmpty()}",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
        )
    }
}

@Composable
private fun WasherAttachSection(
    groups: Map<String, List<PenguinLifeWasherAttachItem>>,
    selectedSkuIds: Set<String>,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    Section(title = "附加商品") {
        groups.forEach { (_, items) ->
            val selected = items.firstOrNull { item -> item.skuId in selectedSkuIds }
            val onePortion =
                items.firstOrNull { item -> item.copies == 1 }
                    ?: items.minByOrNull { item -> item.copies }
                    ?: return@forEach
            val display = selected ?: onePortion
            ListItem(
                headlineContent = {
                    Text(
                        text =
                            items.firstOrNull()?.categoryName?.takeIf { it.isNotBlank() }
                                ?: "附加商品",
                    )
                },
                supportingContent = {
                    display.description?.takeIf { it.isNotBlank() }?.let { description ->
                        Text(text = description)
                    }
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "¥${display.price.orEmpty()} / 份",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(end = Tokens.SpacingMedium),
                        )
                        Switch(
                            checked = selected != null,
                            onCheckedChange = {
                                onAction(
                                    PenguinLifeWasherAction.ToggleAttach(
                                        selected?.skuId ?: onePortion.skuId,
                                    ),
                                )
                            },
                            colors = flashSwitchColors(),
                        )
                    }
                },
            )
        }
    }
}
