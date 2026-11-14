package com.ryanliu.flash.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ryanliu.flash.R

/**
 * 设置页：配置平铺展示，含胖乖生活账户登录与状态分区。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onNavigateBack: () -> Unit) {
    val viewModel: PenguinLifeSettingsViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.userMessage) {
        uiState.userMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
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
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
        PenguinLifeAccountRows(uiState = uiState)
        Button(
            onClick = viewModel::refreshAccountInfo,
            enabled = !uiState.isLoading,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
        ) {
            Text(text = if (uiState.isLoading) "刷新中…" else "刷新")
        }
        OutlinedButton(
            onClick = viewModel::logout,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(text = "退出登录")
        }
    } else {
        PenguinLifeLoginForm(
            uiState = uiState,
            onSendCode = viewModel::sendLoginCode,
            onLogin = viewModel::login,
        )
    }
    HorizontalDivider()
}

@Composable
private fun PenguinLifeAccountRows(uiState: PenguinLifeSettingsUiState) {
    val info = uiState.accountInfo
    ListItem(
        headlineContent = { Text(text = "用户") },
        supportingContent = {
            Text(
                text = info?.userName ?: uiState.session.phone.ifBlank { "—" },
            )
        },
    )
    ListItem(
        headlineContent = { Text(text = "手机号") },
        supportingContent = { Text(text = info?.phone ?: uiState.session.phone.ifBlank { "—" }) },
    )
    ListItem(
        headlineContent = { Text(text = "余额") },
        supportingContent = { Text(text = info?.balanceYuan?.let { "¥$it" } ?: "—") },
    )
    ListItem(
        headlineContent = { Text(text = "小票余额") },
        supportingContent = { Text(text = info?.tokenCoinYuan?.let { "¥$it" } ?: "—") },
    )
}

@Composable
private fun PenguinLifeLoginForm(
    uiState: PenguinLifeSettingsUiState,
    onSendCode: (String) -> Unit,
    onLogin: (String, String) -> Unit,
) {
    var phone by remember { mutableStateOf("") }
    var verify by remember { mutableStateOf("") }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it.filter { ch -> ch.isDigit() }.take(PHONE_LENGTH_MAX) },
            label = { Text(text = "手机号") },
            singleLine = true,
            enabled = !uiState.isLoading,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = verify,
                onValueChange = { verify = it.filter { ch -> ch.isDigit() } },
                label = { Text(text = "验证码") },
                singleLine = true,
                enabled = !uiState.isLoading,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { onSendCode(phone) },
                enabled =
                    phone.length == PHONE_LENGTH_MAX &&
                        uiState.sendCodeCooldownSeconds == 0 &&
                        !uiState.isLoading,
            ) {
                Text(
                    text =
                        if (uiState.sendCodeCooldownSeconds > 0) {
                            "${uiState.sendCodeCooldownSeconds}s"
                        } else {
                            "发送验证码"
                        },
                )
            }
        }
        Button(
            onClick = { onLogin(phone, verify) },
            enabled = phone.length == PHONE_LENGTH_MAX && verify.isNotBlank() && !uiState.isLoading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (uiState.isLoading) "登录中…" else "登录")
        }
    }
}

private const val PHONE_LENGTH_MAX = 11
