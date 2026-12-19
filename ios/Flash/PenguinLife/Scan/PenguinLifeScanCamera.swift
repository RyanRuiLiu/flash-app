import AVFoundation
import SwiftUI

/// 扫码相机控制器：仅在本页生命周期内持有相机会话（离开即停并关灯）。
///
/// 对应 Android 端 CameraX + ML Kit 的 QR 识别路径，iOS 使用 AVFoundation 元数据输出识别二维码。
final class PenguinLifeScanCameraController: NSObject, ObservableObject, AVCaptureMetadataOutputObjectsDelegate {
    private let logger = FlashLogger(name: "PenguinLifeScanCameraPreview")
    private let session = AVCaptureSession()
    private let sessionQueue = DispatchQueue(label: "com.ryanliu.flash.scan-camera")
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var configured = false

    @Published private(set) var streaming = false
    @Published private(set) var torchOn = false
    @Published private(set) var hasFlashUnit = false
    var onBarcodeRawValue: ((String) -> Void)?

    func attach(to hostView: UIView) {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            if !self.configured {
                self.configureSession()
            }
            DispatchQueue.main.async {
                let layer = self.previewLayer ?? AVCaptureVideoPreviewLayer(session: self.session)
                self.previewLayer = layer
                layer.videoGravity = .resizeAspectFill
                layer.frame = hostView.bounds
                hostView.layer.sublayers?.removeAll(where: { $0 is AVCaptureVideoPreviewLayer })
                hostView.layer.addSublayer(layer)
            }
            if !self.session.isRunning {
                self.session.startRunning()
                DispatchQueue.main.async {
                    guard !self.streaming else { return }
                    self.streaming = true
                    OperationTrace.event(
                        logger: self.logger,
                        action: "scan-camera",
                        category: "process",
                        outcome: nil,
                        message: "camera preview streaming"
                    )
                }
            }
        }
    }

    func detach() {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            if self.session.isRunning {
                self.session.stopRunning()
            }
            self.setTorchLocked(false)
        }
    }

    func updatePreviewLayout(_ hostView: UIView) {
        DispatchQueue.main.async { [weak self] in
            self?.previewLayer?.frame = hostView.bounds
        }
    }

    func toggleTorch() {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            self.setTorchLocked(!self.torchOn)
        }
    }

    private func configureSession() {
        configured = true
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        guard
            let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
            let input = try? AVCaptureDeviceInput(device: device),
            session.canAddInput(input)
        else {
            return
        }
        session.addInput(input)
        let output = AVCaptureMetadataOutput()
        guard session.canAddOutput(output) else { return }
        session.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: sessionQueue)
        if output.availableMetadataObjectTypes.contains(.qr) {
            output.metadataObjectTypes = [.qr]
        }
        DispatchQueue.main.async { [weak self] in
            self?.hasFlashUnit = device.hasTorch
        }
        session.sessionPreset = .high
        guard device.isFocusModeSupported(.continuousAutoFocus) else { return }
        do {
            try device.lockForConfiguration()
            defer { device.unlockForConfiguration() }
            device.focusMode = .continuousAutoFocus
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "scan-camera",
                category: "process",
                outcome: "failure",
                message: "camera focus configuration failed: \(OperationTrace.describe(error))"
            )
        }
    }

    private func setTorchLocked(_ enabled: Bool) {
        guard
            let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back),
            device.hasTorch
        else {
            return
        }
        do {
            try device.lockForConfiguration()
            device.torchMode = enabled ? .on : .off
            device.unlockForConfiguration()
            DispatchQueue.main.async { [weak self] in
                self?.torchOn = enabled
            }
        } catch {
            OperationTrace.event(
                logger: logger,
                action: "scan-camera",
                category: "process",
                outcome: "failure",
                message: "camera torch configuration failed: \(OperationTrace.describe(error))"
            )
        }
    }

    func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        let raw =
            metadataObjects
            .compactMap { ($0 as? AVMetadataMachineReadableCodeObject)?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
        guard let raw else { return }
        DispatchQueue.main.async { [weak self] in
            self?.onBarcodeRawValue?(raw)
        }
    }
}

/// 相机预览视图：绑定控制器的预览层并在视图消失时解绑（隐私不常驻）。
struct PenguinLifeScanCameraPreviewView: UIViewRepresentable {
    let controller: PenguinLifeScanCameraController

    func makeUIView(context: Context) -> CameraHostView {
        let view = CameraHostView()
        view.backgroundColor = .black
        controller.attach(to: view)
        return view
    }

    func updateUIView(_ uiView: CameraHostView, context: Context) {
        controller.updatePreviewLayout(uiView)
    }

    static func dismantleUIView(_ uiView: CameraHostView, coordinator: ()) {
        // 控制器由页面模型持有并在页面消失时调用 detach。
    }
}

final class CameraHostView: UIView {
    override func layoutSubviews() {
        super.layoutSubviews()
        layer.sublayers?.forEach { $0.frame = bounds }
    }
}