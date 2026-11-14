package com.ryanliu.flash.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ryanliu.flash.R

/** 登录方式：验证码登录 / Token 登录。 */
private enum class LoginMethod {
    SMS,
    TOKEN,
}

private const val PHONE_LENGTH_MAX = 11

/**
 * 设置页：配置平铺展示，含胖乖生活登录配置分区。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onNavigateBack: () -> Unit) {
    val viewModel: PenguinLifeSettingsViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(uiState.userMessage) {
        uiState.userMessage?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            viewModel.consumeUserMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.navigate_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(innerPadding),
        ) {
            PenguinLifeSection(uiState = uiState, viewModel = viewModel)
        }
    }
}

@Composable
private fun PenguinLifeSection(
    uiState: PenguinLifeSettingsUiState,
    viewModel: PenguinLifeSettingsViewModel,
) {
    Text(
        text = "胖乖生活",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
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

/** 登录态：当前账号 + Token（点击复制）+ 退出登录；不做余额等信息展示。 */
@Composable
private fun PenguinLifeLoggedInRow(
    uiState: PenguinLifeSettingsUiState,
    viewModel: PenguinLifeSettingsViewModel,
    onLogout: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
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
                clipboard.setText(AnnotatedString(token))
                viewModel.showMessage("已复制")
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
    var phone by rememberSaveable { mutableStateOf("") }
    var verify by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf(uiState.lastToken) }

    SingleChoiceSegmentedButtonRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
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
                phone = phone,
                verify = verify,
                onPhoneChange = { phone = it },
                onVerifyChange = { verify = it },
                onSendCode = viewModel::sendLoginCode,
                onLogin = viewModel::login,
            )
        }

        LoginMethod.TOKEN -> {
            PenguinLifeTokenForm(
                uiState = uiState,
                token = token,
                onTokenChange = { token = it },
                onImport = viewModel::importToken,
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
    phone: String,
    verify: String,
    onPhoneChange: (String) -> Unit,
    onVerifyChange: (String) -> Unit,
    onSendCode: (String) -> Unit,
    onLogin: (String, String) -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = phone,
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
            value = verify,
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
                        phone.length == PHONE_LENGTH_MAX && uiState.sendCodeCooldownSeconds == 0,
                    onClick = { onSendCode(phone) },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { onLogin(phone, verify) },
            enabled =
                phone.length == PHONE_LENGTH_MAX && verify.isNotBlank() && !uiState.isLoggingIn,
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
    token: String,
    onTokenChange: (String) -> Unit,
    onImport: (String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = token,
            onValueChange = onTokenChange,
            label = { Text(text = "Token") },
            singleLine = true,
            trailingIcon = {
                if (token.isEmpty()) {
                    TextButton(
                        onClick = { onTokenChange(clipboard.getText()?.text?.trim() ?: "") },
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
            onClick = { onImport(token) },
            enabled = token.isNotBlank() && !uiState.isImporting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (uiState.isImporting) "登录中…" else "登录")
        }
    }
}

/** 退出登录确认底部弹层：注销服务端 / 仅清本地 / 取消。 */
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
        Text(
            text = "退出登录",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            text =
                "注销服务端会话并清除本地：本机登录信息将被清除，服务端 Token 一并失效。" +
                    "仅清除本地登录信息：仅移除本机保存的登录信息，服务端 Token 仍可能有效。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Button(
            onClick = {
                onConfirmLogout()
                onDismiss()
            },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
        ) {
            Text(text = "注销服务端会话并清除本地")
        }
        OutlinedButton(
            onClick = {
                onClearLocal()
                onDismiss()
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
        ) {
            Text(text = "仅清除本地登录信息")
        }
        TextButton(
            onClick = onDismiss,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(text = "取消")
        }
    }
}
