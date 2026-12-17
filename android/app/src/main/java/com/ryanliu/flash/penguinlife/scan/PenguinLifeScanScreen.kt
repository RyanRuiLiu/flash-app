package com.ryanliu.flash.penguinlife.scan

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.ui.theme.Tokens
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeScanScreen")

private const val PAGE_TITLE = "扫一扫"

/** 扫码页：相机取景 + 权限引导 + 识别放行（饮水机开阀回主页，洗衣机进选程序页）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PenguinLifeScanScreen(
    onBack: () -> Unit,
    onOpenWasher: (goodsId: String, deviceName: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PenguinLifeScanViewModel = hiltViewModel(),
) {
    val permission = rememberScanPermissionUi()
    val liveTip by viewModel.liveTip.collectAsStateWithLifecycle()
    val pendingOutcome by viewModel.pendingOutcome.collectAsStateWithLifecycle()
    LaunchedEffect(pendingOutcome) {
        val outcome = pendingOutcome ?: return@LaunchedEffect
        // 先复位再导航：旋转重建组合时事件不会重放，杜绝二次弹栈与二次导航。
        viewModel.onScannedConsumed()
        when (outcome) {
            PenguinLifeScanOutcome.NavigateHome -> {
                onBack()
            }

            is PenguinLifeScanOutcome.OpenWasher -> {
                onOpenWasher(
                    outcome.goodsId,
                    outcome.deviceName,
                )
            }
        }
    }
    PenguinLifeScanScreenContent(
        onBack = onBack,
        hasCameraPermission = permission.granted.value,
        cameraPermissionNeedsSettings = permission.needsSettings.value,
        liveTipMessage = liveTip,
        onBarcodeRawValue = viewModel::onBarcodeRawValue,
        onRequestCameraPermission = { permission.requestPermission() },
        onOpenAppSettings = { permission.openAppSettings() },
        modifier = modifier,
    )
}

/** 相机权限引导态：授权态组合期同步初始化，首帧即正确。 */
internal class PenguinLifeScanPermissionUi(
    val granted: State<Boolean>,
    val needsSettings: State<Boolean>,
    val requestPermission: () -> Unit,
    val openAppSettings: () -> Unit,
)

@Composable
private fun rememberScanPermissionUi(): PenguinLifeScanPermissionUi {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // 组合期同步首查：授权态首帧即挂预览。
    val granted =
        remember {
            mutableStateOf(
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED,
            )
        }
    var needsSettings = rememberSaveable { mutableStateOf(false) }
    var hasAutoRequested by rememberSaveable { mutableStateOf(false) }

    fun refresh(): Boolean = refreshCameraPermission(context, granted, needsSettings)

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { check ->
            applyPermissionResult(
                granted = check,
                state = granted,
                needsSettings = needsSettings,
                activity = activity,
            )
        }
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    refresh()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        if (!granted.value && !needsSettings.value && !hasAutoRequested) {
            hasAutoRequested = true
            logPermissionRequest()
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    return PenguinLifeScanPermissionUi(
        granted = granted,
        needsSettings = needsSettings,
        requestPermission = {
            logPermissionRequest()
            permissionLauncher.launch(Manifest.permission.CAMERA)
        },
        openAppSettings = {
            logPermissionSettings()
            context.startActivity(appDetailsSettingsIntent(context.packageName))
        },
    )
}

private fun applyPermissionResult(
    granted: Boolean,
    state: MutableState<Boolean>,
    needsSettings: MutableState<Boolean>,
    activity: Activity?,
) {
    state.value = granted
    if (granted) {
        needsSettings.value = false
    } else {
        // 系统不再展示对话框时（多次拒绝 / 不再询问），只能去设置页。
        needsSettings.value =
            activity == null ||
            !ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.CAMERA,
            )
    }
    logPermissionResult(granted)
}

private fun refreshCameraPermission(
    context: Context,
    granted: MutableState<Boolean>,
    needsSettings: MutableState<Boolean>,
): Boolean {
    val check =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
    granted.value = check
    if (check) {
        needsSettings.value = false
    }
    return check
}

private fun logPermissionResult(granted: Boolean) {
    OperationTrace.event(
        logger = log,
        action = "scan-permission",
        category = "process",
        outcome = if (granted) "success" else "failure",
        message = "camera permission result granted={}",
        granted,
    )
}

private fun logPermissionRequest() {
    OperationTrace.event(
        logger = log,
        action = "scan-permission-request",
        category = "process",
        outcome = null,
        message = "camera permission requested",
    )
}

private fun logPermissionSettings() {
    OperationTrace.event(
        logger = log,
        action = "scan-permission-settings",
        category = "process",
        outcome = null,
        message = "camera permission settings opened",
    )
}

private fun appDetailsSettingsIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", packageName, null)
    }

/** 扫码页内容（无 Hilt，便于单测）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PenguinLifeScanScreenContent(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    hasCameraPermission: Boolean = false,
    cameraPermissionNeedsSettings: Boolean = false,
    liveTipMessage: String? = null,
    onBarcodeRawValue: (String) -> Unit = {},
    onRequestCameraPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(PAGE_TITLE) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
        ) {
            if (hasCameraPermission) {
                PenguinLifeScanCameraPreview(
                    onBarcodeRawValue = onBarcodeRawValue,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            PenguinLifeScanOverlay(
                hasCameraPermission = hasCameraPermission,
                cameraPermissionNeedsSettings = cameraPermissionNeedsSettings,
                liveTipMessage = liveTipMessage,
                onRequestCameraPermission = onRequestCameraPermission,
                onOpenAppSettings = onOpenAppSettings,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 取景文案层：引导 / 权限 / 瞬时提示（无相机预览时为可点按引导）。 */
@Composable
private fun PenguinLifeScanOverlay(
    hasCameraPermission: Boolean,
    cameraPermissionNeedsSettings: Boolean,
    liveTipMessage: String?,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier.then(
                if (hasCameraPermission) {
                    Modifier
                } else {
                    Modifier.clickable(
                        onClick =
                            if (cameraPermissionNeedsSettings) {
                                onOpenAppSettings
                            } else {
                                onRequestCameraPermission
                            },
                    )
                },
            ),
        contentAlignment =
            if (hasCameraPermission) {
                Alignment.BottomCenter
            } else {
                Alignment.Center
            },
    ) {
        val message =
            if (hasCameraPermission) {
                liveTipMessage ?: PenguinLifeScanScreenCopy.SCAN_GUIDE
            } else if (cameraPermissionNeedsSettings) {
                PenguinLifeScanScreenCopy.CAMERA_PERMISSION_SETTINGS_HINT
            } else {
                PenguinLifeScanScreenCopy.CAMERA_PERMISSION_HINT
            }
        val promptShown = !hasCameraPermission || liveTipMessage != null
        LaunchedEffect(promptShown, message) {
            if (promptShown) {
                OperationTrace.event(log, "user-message", "process", null, "{}", message)
            }
        }
        Text(
            text = message,
            style = MaterialTheme.typography.titleMedium,
            color =
                if (hasCameraPermission) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge)
                    .semantics { contentDescription = message },
        )
    }
}

/** 扫码页固定文案。 */
internal object PenguinLifeScanScreenCopy {
    const val SCAN_GUIDE = "对准设备二维码"
    const val CAMERA_PERMISSION_HINT = "需要相机权限才能扫码，点按此处授权"
    const val CAMERA_PERMISSION_SETTINGS_HINT = "相机权限已关闭，点按前往系统设置开启"
    const val UNSUPPORTED_QR = "暂不支持此二维码类型"
    const val TORCH_ON_CONTENT_DESCRIPTION = "关闭闪光灯"
    const val TORCH_OFF_CONTENT_DESCRIPTION = "开启闪光灯"
}
