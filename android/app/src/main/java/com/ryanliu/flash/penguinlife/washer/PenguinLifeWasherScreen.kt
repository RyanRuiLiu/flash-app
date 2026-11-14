package com.ryanliu.flash.penguinlife.washer

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionCopy
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSessionState
import com.ryanliu.flash.ui.theme.Tokens

/** 洗衣机选程序页：原版分区逻辑 + 应用新视觉语言。 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongMethod")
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
            TopAppBar(
                title = { Text(text = "洗衣机") },
                navigationIcon = {
                    OutlinedButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.padding(horizontal = Tokens.SpacingLarge),
                    ) {
                        Text(text = stringResource(R.string.navigate_back))
                    }
                },
            )
        },
        bottomBar = {
            if (primaryAction.label != null) {
                Column(modifier = Modifier.fillMaxWidth().padding(Tokens.SpacingLarge)) {
                    Button(
                        onClick = {
                            primaryAction.action?.let { action ->
                                viewModel.onAction(action, activity)
                            }
                        },
                        enabled = primaryAction.enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = primaryAction.label)
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .padding(innerPadding)
                    .fillMaxWidth(),
        ) {
            when {
                uiState.phase == PenguinLifeWasherPhase.Loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(Tokens.SpacingLarge),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.padding(Tokens.SpacingLarge))
                    }
                }

                uiState.device == null -> {
                    Text(
                        text = uiState.errorMessage ?: "洗衣机",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(Tokens.SpacingLarge),
                    )
                }

                else -> {
                    WasherFormContent(
                        uiState = uiState,
                        onAction = { action ->
                            viewModel.onAction(action, activity)
                        },
                    )
                }
            }
        }
    }
}

private fun PenguinLifeWasherViewModel.onConfirmAction(action: PenguinLifeWasherAction) {
    onAction(action, null)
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
            headlineContent = { Text(text = uiState.deviceName.ifBlank { "洗衣机" }) },
            supportingContent = { Text(text = "洗衣设备") },
        )
        val announcement = uiState.device?.announcementContent
        if (!announcement.isNullOrBlank()) {
            WasherMessageRow(text = announcement, isError = false)
        }
        val deviceError = uiState.device?.deviceErrorMsg
        if (!deviceError.isNullOrBlank()) {
            WasherMessageRow(text = deviceError, isError = true)
        }
        val phaseMessage =
            when (uiState.phase) {
                PenguinLifeWasherPhase.Running -> PenguinLifeWasherSessionCopy.WASHER_STARTED
                PenguinLifeWasherPhase.Completed -> PenguinLifeWasherSessionCopy.WASHER_DONE
                else -> null
            }
        phaseMessage?.let { message ->
            WasherMessageRow(text = message, isError = false)
        }
        uiState.errorMessage?.let { message ->
            WasherMessageRow(text = message, isError = true)
        }
    }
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
    skus: List<com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSku>,
    selectedSkuId: String?,
    onAction: (PenguinLifeWasherAction) -> Unit,
) {
    Section(title = "洗衣类型") {
        skus.forEach { sku ->
            val subtitle =
                listOfNotNull(
                    sku.unit?.takeIf { it.isNotBlank() }?.let { minutes -> "约${minutes}分钟" },
                    sku.feature?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
            ListItem(
                headlineContent = {
                    Text(
                        text = sku.name.orEmpty(),
                        fontWeight =
                            if (selectedSkuId == sku.skuId) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                    )
                },
                supportingContent = { Text(text = subtitle) },
                trailingContent = {
                    Text(text = "¥${sku.discountPrice ?: sku.price.orEmpty()}")
                },
                modifier =
                    Modifier.clickable(
                        enabled = sku.scanAvailable,
                        onClick = { onAction(PenguinLifeWasherAction.SelectSku(sku.skuId)) },
                    ),
            )
        }
    }
}

@Composable
private fun WasherAttachSection(
    groups:
        Map<String, List<com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherAttachItem>>,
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
                        )
                    }
                },
            )
        }
    }
}
