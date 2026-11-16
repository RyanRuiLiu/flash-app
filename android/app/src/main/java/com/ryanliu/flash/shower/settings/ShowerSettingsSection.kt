package com.ryanliu.flash.shower.settings

import android.content.ClipData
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import kotlinx.coroutines.launch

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
        uiState.pairInputs.forEachIndexed { index, pair ->
            ShowerPairRow(
                index = index,
                pair = pair,
                onAction = viewModel::onAction,
            )
        }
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
