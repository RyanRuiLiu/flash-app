package com.ryanliu.flash.shower.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.flashSwitchColors

/** 浴室状态设置分区：启用开关 + API Key + 账号密码对列表（可增删）+ 清除本地凭据。 */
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
        ListItem(
            headlineContent = { Text(text = "启用浴室状态") },
            trailingContent = {
                Switch(
                    checked = uiState.preferencesReady && uiState.enabled,
                    onCheckedChange = {
                        viewModel.onAction(ShowerSettingsAction.EnabledChange(it))
                    },
                    colors = flashSwitchColors(),
                )
            },
        )
        if (uiState.preferencesReady && uiState.enabled) {
            ShowerCredentialInputs(
                uiState = uiState,
                onAction = viewModel::onAction,
            )
        }
        HorizontalDivider()
    }
}

@Composable
private fun ShowerCredentialInputs(
    uiState: ShowerSettingsUiState,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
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
        )
        uiState.pairInputs.forEachIndexed { index, pair ->
            ShowerPairRow(
                index = index,
                pair = pair,
                onAction = onAction,
            )
        }
        OutlinedButton(
            onClick = { onAction(ShowerSettingsAction.AddPair) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
        ) {
            Text(text = "添加账号")
        }
        ShowerSaveButton(
            enabled = uiState.apikeyInput.isNotBlank() && !uiState.isSaving,
            isSaving = uiState.isSaving,
            onAction = onAction,
        )
        ShowerClearCredentials(
            enabled = uiState.preferencesReady && uiState.enabled,
            isConfirmVisible = uiState.isClearConfirmVisible,
            onAction = onAction,
        )
    }
}

@Composable
private fun ShowerPairRow(
    index: Int,
    pair: ShowerPairInput,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.SpacingXSmall),
    ) {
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
            modifier = Modifier.weight(1f),
            label = { Text(text = "密码") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
        )
        IconButton(
            onClick = { onAction(ShowerSettingsAction.RemovePair(index)) },
            modifier =
                Modifier.semantics { contentDescription = "删除该账号" },
        ) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = null,
            )
        }
    }
}

@Composable
private fun ShowerSaveButton(
    enabled: Boolean,
    isSaving: Boolean,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Button(
        onClick = { onAction(ShowerSettingsAction.SaveCredentials) },
        enabled = enabled,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
    ) {
        Text(text = if (isSaving) "保存中…" else "保存")
    }
}

@Composable
private fun ShowerClearCredentials(
    enabled: Boolean,
    isConfirmVisible: Boolean,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    ListItem(
        headlineContent = {
            Text(
                text = "清除本地凭据",
                color = MaterialTheme.colorScheme.error,
            )
        },
        modifier =
            Modifier.clickable(
                enabled = enabled,
                onClick = { onAction(ShowerSettingsAction.RequestClearCredentials) },
            ),
    )
    if (isConfirmVisible) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.SpacingLarge),
            horizontalArrangement = Arrangement.spacedBy(Tokens.SpacingMedium),
        ) {
            OutlinedButton(
                onClick = { onAction(ShowerSettingsAction.ConfirmClearCredentials) },
                modifier = Modifier.weight(1f),
            ) {
                Text(text = "确认清除")
            }
            OutlinedButton(
                onClick = { onAction(ShowerSettingsAction.DismissClearCredentials) },
                modifier = Modifier.weight(1f),
            ) {
                Text(text = "取消")
            }
        }
    }
}
