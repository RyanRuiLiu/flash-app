package com.ryanliu.flash.shower.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.flashSwitchColors

/** 浴室状态设置分区：启用开关 + 账密三字段 + 清除本地凭据。 */
@Composable
fun ShowerSettingsSection(
    modifier: Modifier = Modifier,
    viewModel: ShowerSettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(uiState.userMessage) {
        uiState.userMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.onAction(ShowerSettingsAction.UserMessageShown)
        }
    }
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
            ShowerAccountFields(
                uiState = uiState,
                onAction = viewModel::onAction,
            )
        }
        HorizontalDivider()
    }
}

@Composable
private fun ShowerAccountFields(
    uiState: ShowerSettingsUiState,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    val fieldsEnabled = !uiState.isSaving
    Column(modifier = Modifier.fillMaxWidth()) {
        ShowerCredentialInputs(
            uiState = uiState,
            fieldsEnabled = fieldsEnabled,
            onAction = onAction,
        )
        ShowerSaveButton(
            uiState = uiState,
            onAction = onAction,
        )
        ShowerClearCredentials(
            uiState = uiState,
            onAction = onAction,
        )
    }
}

@Composable
private fun ShowerCredentialInputs(
    uiState: ShowerSettingsUiState,
    fieldsEnabled: Boolean,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = uiState.tokenInput,
            onValueChange = { onAction(ShowerSettingsAction.TokenInputChange(it)) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.SpacingLarge),
            enabled = fieldsEnabled,
            label = { Text(text = "身份标识") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
        )
        OutlinedTextField(
            value = uiState.studentIdInput,
            onValueChange = { onAction(ShowerSettingsAction.StudentIdInputChange(it)) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
            enabled = fieldsEnabled,
            label = { Text(text = "学号") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
        )
        OutlinedTextField(
            value = uiState.passwordInput,
            onValueChange = { onAction(ShowerSettingsAction.PasswordInputChange(it)) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.SpacingLarge),
            enabled = fieldsEnabled,
            label = { Text(text = "密码") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.NumberPassword,
                    imeAction = ImeAction.Done,
                ),
        )
    }
}

@Composable
private fun ShowerSaveButton(
    uiState: ShowerSettingsUiState,
    onAction: (ShowerSettingsAction) -> Unit,
) {
    Button(
        onClick = { onAction(ShowerSettingsAction.SaveCredentials) },
        enabled = uiState.canSave,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge, vertical = Tokens.SpacingXSmall),
    ) {
        Text(text = if (uiState.isSaving) "保存中…" else "保存")
    }
}

@Composable
private fun ShowerClearCredentials(
    uiState: ShowerSettingsUiState,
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
                enabled = uiState.preferencesReady && uiState.enabled,
                onClick = { onAction(ShowerSettingsAction.RequestClearCredentials) },
            ),
    )
    if (uiState.isClearConfirmVisible) {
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
