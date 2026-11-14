package com.ryanliu.flash.penguinlife

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.ui.theme.Tokens
import com.ryanliu.flash.ui.theme.flashSwitchColors
import kotlinx.coroutines.launch

private const val PHONE_LENGTH_MAX = 11

/**
 * 胖乖生活设置分区：登录配置（验证码 / Token）与退出登录。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PenguinLifeSettingsSection() {
    val viewModel: PenguinLifeSettingsViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(uiState.userMessage) {
        uiState.userMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.consumeUserMessage()
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "胖乖生活",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier =
                Modifier.padding(
                    horizontal = Tokens.SpacingLarge,
                    vertical = Tokens.SpacingXSmall,
                ),
        )
        if (uiState.isLoggedIn) {
            PenguinLifeLoggedInRow(
                uiState = uiState,
                viewModel = viewModel,
                onLogout = viewModel::requestLogout,
            )
        } else {
            PenguinLifeLoginMethods(uiState = uiState, viewModel = viewModel)
        }
        HorizontalDivider()
        LogoutConfirmSheet(
            visible = uiState.isLogoutConfirmVisible,
            onConfirmLogout = viewModel::confirmLogout,
            onClearLocal = viewModel::confirmClearLocalSession,
            onDismiss = viewModel::dismissLogout,
        )
    }
}

/** 登录态：当前账号 + Token（点击复制）+ 退出登录；不做余额等信息展示。 */
@Composable
private fun PenguinLifeLoggedInRow(
    uiState: PenguinLifeSettingsUiState,
    viewModel: PenguinLifeSettingsViewModel,
    onLogout: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val accountLabel = uiState.session.phone.ifBlank { "已登录" }
    ListItem(
        headlineContent = { Text(text = "当前账号") },
        supportingContent = { Text(text = accountLabel) },
        trailingContent = {
            OutlinedButton(onClick = onLogout) {
                Text(text = "退出登录")
            }
        },
    )
    val token = uiState.session.token
    ListItem(
        headlineContent = { Text(text = "Token") },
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
    val usePoints by viewModel.usePointsDiscount.collectAsStateWithLifecycle()
    ListItem(
        headlineContent = { Text(text = "使用积分抵扣") },
        trailingContent = {
            Switch(
                checked = usePoints,
                onCheckedChange = { viewModel.setUsePointsDiscount(it) },
                colors = flashSwitchColors(),
            )
        },
    )
}

/** 未登录态：Segmented 切换两种登录方式；表单输入在切换间保留。 */
@Composable
private fun PenguinLifeLoginMethods(
    uiState: PenguinLifeSettingsUiState,
    viewModel: PenguinLifeSettingsViewModel,
) {
    var selectedMethod by rememberSaveable { mutableIntStateOf(LoginMethod.SMS.ordinal) }

    SingleChoiceSegmentedButtonRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge),
    ) {
        LoginMethod.entries.forEachIndexed { index, method ->
            SegmentedButton(
                shape =
                    SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = LoginMethod.entries.size,
                    ),
                onClick = { selectedMethod = index },
                selected = selectedMethod == index,
                label = { Text(text = method.label()) },
            )
        }
    }
    when (LoginMethod.entries[selectedMethod]) {
        LoginMethod.SMS -> {
            PenguinLifeSmsForm(
                uiState = uiState,
                onPhoneChange = { viewModel.onLoginFieldChange(PenguinLifeLoginField.PHONE, it) },
                onVerifyChange = { viewModel.onLoginFieldChange(PenguinLifeLoginField.VERIFY, it) },
                onSendCode = { viewModel.sendLoginCode() },
                onLogin = { viewModel.login() },
            )
        }

        LoginMethod.TOKEN -> {
            PenguinLifeTokenForm(
                uiState = uiState,
                onTokenChange = { viewModel.onLoginFieldChange(PenguinLifeLoginField.TOKEN, it) },
                onImport = { viewModel.importToken() },
            )
        }
    }
}

private fun LoginMethod.label(): String =
    when (this) {
        LoginMethod.SMS -> "验证码登录"
        LoginMethod.TOKEN -> "Token 登录"
    }

/** 验证码登录表单：手机号 + 验证码（内嵌获取验证码）。 */
@Composable
private fun PenguinLifeSmsForm(
    uiState: PenguinLifeSettingsUiState,
    onPhoneChange: (String) -> Unit,
    onVerifyChange: (String) -> Unit,
    onSendCode: () -> Unit,
    onLogin: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge),
        verticalArrangement = Arrangement.spacedBy(Tokens.SpacingXSmall),
    ) {
        OutlinedTextField(
            value = uiState.phoneInput,
            onValueChange = {
                onPhoneChange(
                    it
                        .filter { ch ->
                            ch.isDigit()
                        }.take(PHONE_LENGTH_MAX),
                )
            },
            label = { Text(text = "手机号") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Next,
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = uiState.verifyInput,
            onValueChange = { onVerifyChange(it.filter { ch -> ch.isDigit() }) },
            label = { Text(text = "验证码") },
            singleLine = true,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
            trailingIcon = {
                SendCodeAction(
                    cooldownSeconds = uiState.sendCodeCooldownSeconds,
                    enabled =
                        uiState.phoneInput.length == PHONE_LENGTH_MAX &&
                            uiState.sendCodeCooldownSeconds == 0,
                    onClick = onSendCode,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onLogin,
            enabled =
                uiState.phoneInput.length == PHONE_LENGTH_MAX &&
                    uiState.verifyInput.isNotBlank() &&
                    !uiState.isLoggingIn,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (uiState.isLoggingIn) "登录中…" else "登录")
        }
    }
}

/** 获取验证码动作：宽度以最宽文案锚定，冷却倒计时切换时不抖动。 */
@Composable
private fun SendCodeAction(
    cooldownSeconds: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "获取验证码",
                modifier = Modifier.alpha(0f),
                maxLines = 1,
            )
            Text(
                text = if (cooldownSeconds > 0) "${cooldownSeconds}s" else "获取验证码",
                maxLines = 1,
            )
        }
    }
}

/** Token 登录表单：粘贴既有 token，经服务端校验后保存会话。 */
@Composable
private fun PenguinLifeTokenForm(
    uiState: PenguinLifeSettingsUiState,
    onTokenChange: (String) -> Unit,
    onImport: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.SpacingLarge),
        verticalArrangement = Arrangement.spacedBy(Tokens.SpacingXSmall),
    ) {
        OutlinedTextField(
            value = uiState.tokenInput,
            onValueChange = onTokenChange,
            label = { Text(text = "Token") },
            singleLine = true,
            trailingIcon = {
                if (uiState.tokenInput.isEmpty()) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                val entry = clipboard.getClipEntry()
                                val text = entry?.clipData?.getItemAt(0)?.text
                                onTokenChange(text?.toString()?.trim() ?: "")
                            }
                        },
                    ) {
                        Text(text = "粘贴")
                    }
                } else {
                    TextButton(onClick = { onTokenChange("") }) {
                        Text(text = "清除")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = onImport,
            enabled = uiState.tokenInput.isNotBlank() && !uiState.isImporting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (uiState.isImporting) "登录中…" else "登录")
        }
    }
}

/** 退出登录确认底部弹层。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogoutConfirmSheet(
    visible: Boolean,
    onConfirmLogout: () -> Unit,
    onClearLocal: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) {
        return
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.SpacingXLarge)
                    .padding(bottom = Tokens.SheetContentBottomPadding),
        ) {
            Text(
                text = "退出登录",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = Tokens.SpacingXSmall),
            )
            Text(
                text =
                    "注销服务端会话并清除本地：本机登录信息将被清除，服务端 Token 一并失效。" +
                        "仅清除本地登录信息：仅移除本机保存的登录信息，服务端 Token 仍可能有效。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Tokens.SpacingXLarge),
            )
            LogoutSheetButton(
                label = "注销服务端会话并清除本地",
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                onClick = {
                    onConfirmLogout()
                    onDismiss()
                },
            )
            LogoutSheetButton(
                label = "仅清除本地登录信息",
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = {
                    onClearLocal()
                    onDismiss()
                },
            )
            OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(text = "取消")
            }
        }
    }
}

@Composable
private fun LogoutSheetButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = containerColor,
                contentColor = contentColor,
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = Tokens.SpacingXSmall),
    ) {
        Text(text = label)
    }
}

/** 登录方式。 */
private enum class LoginMethod {
    SMS,
    TOKEN,
}
