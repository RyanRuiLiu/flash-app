package com.ryanliu.flash.penguinlife.scan

import android.content.Context
import androidx.camera.core.ImageAnalysis
import androidx.camera.view.LifecycleCameraController
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode

/**
 * 扫一扫相机资源持有者：controller 与 ML Kit 解码器跨页面保留（进程级单例），
 * 重进页免除解码模型重复装载与控制器重建；相机硬件随页面生命周期开合（隐私不常驻）。
 */
internal object PenguinLifeScanCameraHolder {
    private var controller: LifecycleCameraController? = null
    private var scanner: BarcodeScanner? = null

    /** 图像分析控制器（applicationContext 持有，不泄漏页面）。 */
    fun controller(context: Context): LifecycleCameraController =
        controller
            ?: LifecycleCameraController(context.applicationContext)
                .apply {
                    setEnabledUseCases(LifecycleCameraController.IMAGE_ANALYSIS)
                    imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                    isPinchToZoomEnabled = true
                    isTapToFocusEnabled = true
                }.also { controller = it }

    /** QR 解码器（ZoomSuggestion 辅助远码自动拉近）。 */
    fun scanner(cameraController: LifecycleCameraController): BarcodeScanner =
        scanner ?: createScanner(cameraController).also { scanner = it }

    private fun createScanner(cameraController: LifecycleCameraController): BarcodeScanner {
        val zoomCallback =
            ZoomSuggestionOptions.ZoomCallback { zoomRatio ->
                val maxZoom =
                    cameraController.zoomState.value?.maxZoomRatio
                        ?: FALLBACK_MAX_ZOOM_RATIO
                cameraController.setZoomRatio(zoomRatio.coerceIn(1f, maxZoom))
                true
            }
        return BarcodeScanning.getClient(
            BarcodeScannerOptions
                .Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAllPotentialBarcodes()
                .setZoomSuggestionOptions(
                    ZoomSuggestionOptions
                        .Builder(zoomCallback)
                        .setMaxSupportedZoomRatio(FALLBACK_MAX_ZOOM_RATIO)
                        .build(),
                ).build(),
        )
    }

    private const val FALLBACK_MAX_ZOOM_RATIO = 10f
}
