package com.ryanliu.flash.xinghuo

import android.content.ClipData
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.ui.component.FlashToastEffect
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.flashSwitchColors
import kotlinx.coroutines.launch

/**
 * 星火助手设置分区：启用开关（默认关）+ 账密登录；已登录显示账号与 Token（点击复制）。
 */
@Composable
fun XinghuoSettingsSection(
    modifier: Modifier = Modifier,
    viewModel: XinghuoSettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    FlashToastEffect(messages = viewModel.messages)
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "星火助手",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier =
                Modifier.padding(
                    horizontal = Tokens.SpacingLarge,
                    vertical = Tokens.SpacingXSmall,
                ),
        )
        ListItem(
            content = { Text(text = "启用星火助手") },
            trailingContent = {
                Switch(
                    checked = uiState.enabled,
                    onCheckedChange = viewModel::onEnabledChange,
                    colors = flashSwitchColors(),
                )
            },
        )
        if (uiState.enabled) {
            if (uiState.isLoggedIn) {
                XinghuoLoggedInRows(uiState = uiState, viewModel = viewModel)
            } else {
                XinghuoLoginForm(
                    uiState = uiState,
                    onAccountChange = viewModel::onAccountChange,
                    onPasswordChange = viewModel::onPasswordChange,
                    onLogin = viewModel::login,
                )
            }
        }
        HorizontalDivider()
    }
}

/** 已登录态：当前账号 + Token（点击复制）+ 退出登录。 */
@Composable
private fun XinghuoLoggedInRows(
    uiState: XinghuoSettingsUiState,
    viewModel: XinghuoSettingsViewModel,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    ListItem(
        content = { Text(text = "当前账号") },
        supportingContent = {
            Text(
                text = uiState.session.account,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            OutlinedButton(onClick = viewModel::logout) {
                Text(text = "退出登录")
            }
        },
    )
    val token = uiState.session.token
    ListItem(
        content = { Text(text = "Token") },
        supportingContent = {
            Text(
                text = token,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier =
            Modifier.clickable(enabled = token.isNotBlank()) {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("token", token)))
                }
                viewModel.showMessage("已复制")
            },
    )
}

/** 账密登录表单。 */
@Composable
private fun XinghuoLoginForm(
    uiState: XinghuoSettingsUiState,
    onAccountChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onLogin: () -> Unit,
) {
    val passwordState = rememberTextFieldState(initialText = uiState.passwordInput)
    LaunchedEffect(passwordState) {
        snapshotFlow { passwordState.text.toString() }.collect(onPasswordChange)
    }
    LaunchedEffect(uiState.passwordInput) {
        if (passwordState.text.toString() != uiState.passwordInput) {
            passwordState.setTextAndPlaceCursorAtEnd(uiState.passwordInput)
        }
    }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge),
    ) {
        OutlinedTextField(
            value = uiState.accountInput,
            onValueChange = onAccountChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = "账号") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next,
                ),
        )
        OutlinedSecureTextField(
            state = passwordState,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(text = "密码") },
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
        )
        Button(
            onClick = onLogin,
            enabled =
                uiState.accountInput.isNotBlank() &&
                    uiState.passwordInput.isNotBlank() &&
                    !uiState.isLoggingIn,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (uiState.isLoggingIn) "登录中…" else "登录")
        }
    }
}
