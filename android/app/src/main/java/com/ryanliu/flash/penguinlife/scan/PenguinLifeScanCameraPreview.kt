package com.ryanliu.flash.penguinlife.scan

import android.view.ViewGroup
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.TorchState
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.ryanliu.flash.R
import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.ui.theme.Tokens
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeScanCameraPreview")

/**
 * CameraX [PreviewView] + [MlKitAnalyzer] QR 识别（官方 LifecycleCameraController 路径）。
 *
 * - 捏合缩放 / 点按对焦：CameraController 默认能力（显式开启）。
 * - 手电筒：`enableTorch` + `torchState`（官方 API）。
 * - ML Kit ZoomSuggestion：辅助自动拉近，上限跟随相机 `maxZoomRatio`。
 * - 首帧前取景区显示启动转圈（`previewStreamState` IDLE → STREAMING）。
 *
 * 解码器与控制器跨页面保留（[PenguinLifeScanCameraHolder]）；相机硬件仅在
 * 本页生命周期内绑定，离开即解绑并关灯（隐私不常驻）。
 */
@Composable
internal fun PenguinLifeScanCameraPreview(
    onBarcodeRawValue: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var torchOn by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var streaming by remember { mutableStateOf(false) }
    val cameraController = rememberScanCameraController()
    val barcodeScanner = rememberScanBarcodeScanner(cameraController)

    PenguinLifeScanCameraBinding(
        lifecycleOwner = LocalLifecycleOwner.current,
        cameraController = cameraController,
        barcodeScanner = barcodeScanner,
        onBarcodeRawValue = onBarcodeRawValue,
        onTorchStateChanged = { torchOn = it },
        onFlashUnitAvailable = { hasFlashUnit = it },
    )

    Box(modifier = modifier) {
        ScanPreviewView(
            cameraController = cameraController,
            onStreamStateChanged = { streaming = it },
            modifier = Modifier.fillMaxSize(),
        )
        if (!streaming) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        if (hasFlashUnit) {
            ScanTorchButton(
                torchOn = torchOn,
                onToggleTorch = { cameraController.enableTorch(!torchOn) },
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(Tokens.SpacingLarge),
            )
        }
    }
}

/** 相机绑定与清理：torch 观察 / 闪光单元探测 / QR 分析器 / 生命周期绑定。 */
@Composable
private fun PenguinLifeScanCameraBinding(
    lifecycleOwner: LifecycleOwner,
    cameraController: LifecycleCameraController,
    barcodeScanner: BarcodeScanner,
    onBarcodeRawValue: (String) -> Unit,
    onTorchStateChanged: (Boolean) -> Unit,
    onFlashUnitAvailable: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val latestOnBarcode by rememberUpdatedState(onBarcodeRawValue)

    DisposableEffect(lifecycleOwner, cameraController, barcodeScanner) {
        val torchObserver =
            Observer<Int> { state ->
                onTorchStateChanged(state == TorchState.ON)
            }
        cameraController.torchState.observe(lifecycleOwner, torchObserver)
        cameraController.initializationFuture.addListener(
            {
                onFlashUnitAvailable(cameraController.cameraInfo?.hasFlashUnit() == true)
            },
            mainExecutor,
        )
        cameraController.setImageAnalysisAnalyzer(
            mainExecutor,
            MlKitAnalyzer(
                listOf(barcodeScanner),
                ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                mainExecutor,
            ) { result ->
                val raw =
                    result
                        ?.getValue(barcodeScanner)
                        .orEmpty()
                        .asSequence()
                        .mapNotNull { barcode -> barcode.rawValue?.trim() }
                        .firstOrNull { it.isNotEmpty() }
                if (raw != null) {
                    latestOnBarcode(raw)
                }
            },
        )
        cameraController.bindToLifecycle(lifecycleOwner)
        onDispose {
            cameraController.enableTorch(false)
            cameraController.torchState.removeObserver(torchObserver)
            cameraController.clearImageAnalysisAnalyzer()
            cameraController.unbind()
        }
    }
}

/** 相机控制器（跨页保留）：仅图像分析用例，捏合缩放与点按对焦显式开启。 */
@Composable
private fun rememberScanCameraController(): LifecycleCameraController {
    val context = LocalContext.current
    return remember(context) { PenguinLifeScanCameraHolder.controller(context) }
}

/** QR 解码器（跨页保留）。 */
@Composable
private fun rememberScanBarcodeScanner(
    cameraController: LifecycleCameraController,
): BarcodeScanner =
    remember(cameraController) { PenguinLifeScanCameraHolder.scanner(cameraController) }

/** [PreviewView] 绑定控制器并观察首帧状态：FILL_CENTER + COMPATIBLE（TextureView，官方建议用于叠层）。 */
@Composable
private fun ScanPreviewView(
    cameraController: LifecycleCameraController,
    onStreamStateChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { mutableStateOf<PreviewView?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            PreviewView(viewContext)
                .apply {
                    layoutParams =
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    controller = cameraController
                }.also { view -> previewView.value = view }
        },
        update = { view ->
            view.scaleType = PreviewView.ScaleType.FILL_CENTER
            view.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            view.controller = cameraController
        },
    )
    previewView.value?.let { view ->
        DisposableEffect(view) {
            var wasStreaming = false
            val observer =
                Observer<PreviewView.StreamState> { state ->
                    val streaming = state == PreviewView.StreamState.STREAMING
                    if (streaming && !wasStreaming) {
                        OperationTrace.event(
                            logger = log,
                            action = "scan-camera",
                            category = "process",
                            outcome = null,
                            message = "camera preview streaming",
                        )
                    }
                    wasStreaming = streaming
                    onStreamStateChanged(streaming)
                }
            view.previewStreamState.observe(lifecycleOwner, observer)
            onDispose {
                view.previewStreamState.removeObserver(observer)
            }
        }
    }
}

/** 手电筒按钮：有闪光单元才渲染，官方 `enableTorch` 切换。 */
@Composable
private fun ScanTorchButton(
    torchOn: Boolean,
    onToggleTorch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onToggleTorch,
        modifier = modifier,
        colors =
            IconButtonDefaults.iconButtonColors(
                contentColor = Color.White,
            ),
    ) {
        Icon(
            painter =
                painterResource(
                    if (torchOn) {
                        R.drawable.ic_device_torch_on
                    } else {
                        R.drawable.ic_device_torch_off
                    },
                ),
            contentDescription =
                if (torchOn) {
                    PenguinLifeScanScreenCopy.TORCH_ON_CONTENT_DESCRIPTION
                } else {
                    PenguinLifeScanScreenCopy.TORCH_OFF_CONTENT_DESCRIPTION
                },
        )
    }
}
