import AVFoundation
import SwiftUI
import UIKit

/// 相机权限引导态：授权态同步首查，首帧即正确。
final class PenguinLifeScanPermissionModel: ObservableObject {
    private let logger = FlashLogger(name: "PenguinLifeScanScreen")
    @Published private(set) var granted: Bool
    @Published private(set) var needsSettings: Bool = false
    private var hasAutoRequested = false

    init() {
        granted = AVCaptureDevice.authorizationStatus(for: .video) == .authorized
    }

    func onAppear() {
        refresh()
        if !granted && !needsSettings && !hasAutoRequested {
            hasAutoRequested = true
            requestPermission()
        }
    }

    func refresh() {
        let status = AVCaptureDevice.authorizationStatus(for: .video)
        granted = status == .authorized
        if granted {
            needsSettings = false
        } else if status == .denied || status == .restricted {
            needsSettings = true
        }
    }

    func requestPermission() {
        logPermissionRequest()
        let status = AVCaptureDevice.authorizationStatus(for: .video)
        if status == .notDetermined {
            AVCaptureDevice.requestAccess(for: .video) { [weak self] ok in
                DispatchQueue.main.async {
                    self?.granted = ok
                    self?.needsSettings = !ok
                    self?.logPermissionResult(ok)
                }
            }
        } else {
            refresh()
            if !granted {
                needsSettings = true
            }
        }
    }

    func openAppSettings() {
        logPermissionSettings()
        if let url = URL(string: UIApplication.openSettingsURLString) {
            UIApplication.shared.open(url)
        }
    }

    private func logPermissionResult(_ granted: Bool) {
        OperationTrace.event(
            logger: logger,
            action: "scan-permission",
            category: "process",
            outcome: granted ? "success" : "failure",
            message: "camera permission result granted=\(granted)"
        )
    }

    private func logPermissionRequest() {
        OperationTrace.event(
            logger: logger,
            action: "scan-permission-request",
            category: "process",
            outcome: nil,
            message: "camera permission requested"
        )
    }

    private func logPermissionSettings() {
        OperationTrace.event(
            logger: logger,
            action: "scan-permission-settings",
            category: "process",
            outcome: nil,
            message: "camera permission settings opened"
        )
    }
}

/// 扫码页：相机取景 + 权限引导 + 识别放行（洗衣机进选程序页，饮水机回首页开阀）。
struct PenguinLifeScanView: View {
    let onOpenWasher: (String, String) -> Void
    let onNavigateHome: () -> Void
    private let logger = FlashLogger(name: "PenguinLifeScanScreen")
    @StateObject private var viewModel: PenguinLifeScanViewModel
    @StateObject private var permission = PenguinLifeScanPermissionModel()
    @StateObject private var camera = PenguinLifeScanCameraController()

    init(
        onOpenWasher: @escaping (_ goodsId: String, _ deviceName: String) -> Void,
        onNavigateHome: @escaping () -> Void,
        viewModel: @autoclosure @escaping () -> PenguinLifeScanViewModel
    ) {
        self.onOpenWasher = onOpenWasher
        self.onNavigateHome = onNavigateHome
        _viewModel = StateObject(wrappedValue: viewModel())
    }

    private var overlayMessage: String {
        if permission.granted {
            return viewModel.liveTip ?? PenguinLifeScanScreenCopy.scanGuide
        }
        return permission.needsSettings
            ? PenguinLifeScanScreenCopy.cameraPermissionSettingsHint
            : PenguinLifeScanScreenCopy.cameraPermissionHint
    }

    private var promptShown: Bool {
        !permission.granted || viewModel.liveTip != nil
    }

    var body: some View {
        Group {
            if permission.granted {
                cameraContent
            } else {
                permissionContent
            }
        }
        .navigationTitle("扫一扫")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                if permission.granted && camera.hasFlashUnit {
                    Button {
                        camera.toggleTorch()
                    } label: {
                        Image(systemName: camera.torchOn ? "flashlight.on.fill" : "flashlight.off.fill")
                    }
                    .accessibilityLabel(
                        camera.torchOn
                            ? PenguinLifeScanScreenCopy.torchOnContentDescription
                            : PenguinLifeScanScreenCopy.torchOffContentDescription
                    )
                }
            }
        }
        .task(id: overlayMessage) {
            if promptShown {
                OperationTrace.event(
                    logger: logger,
                    action: "user-message",
                    category: "process",
                    outcome: nil,
                    message: overlayMessage
                )
            }
        }
        .onAppear {
            permission.onAppear()
            camera.onBarcodeRawValue = { raw in
                viewModel.onBarcodeRawValue(raw)
            }
        }
        .onDisappear {
            camera.detach()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
            permission.refresh()
        }
        .onReceive(viewModel.$pendingOutcome) { outcome in
            guard let outcome else { return }
            // 先复位再导航：事件不重放，杜绝二次导航。
            viewModel.onScannedConsumed()
            switch outcome {
            case .openWasher(let goodsId, let deviceName):
                onOpenWasher(goodsId, deviceName)
            case .navigateHome:
                onNavigateHome()
            }
        }
    }

    private var cameraContent: some View {
        ZStack {
            Color.black
            PenguinLifeScanCameraPreviewView(controller: camera)
            if !camera.streaming {
                ProgressView()
                    .tint(.white)
            }
            VStack {
                Spacer()
                Text(overlayMessage)
                    .font(FlashTypography.bodyMedium)
                    .foregroundStyle(.primary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, FlashTokens.spacingLarge)
                    .padding(.vertical, 10)
                    .background(
                        .regularMaterial,
                        in: RoundedRectangle(cornerRadius: 14, style: .continuous)
                    )
                    .padding(.horizontal, FlashTokens.spacingXLarge)
                    .padding(.bottom, 32)
                    .accessibilityLabel(overlayMessage)
            }
        }
        .ignoresSafeArea(edges: .bottom)
    }

    private var permissionContent: some View {
        ContentUnavailableView {
            Label("需要相机权限", systemImage: "camera")
        } description: {
            Text(overlayMessage)
        } actions: {
            Button(permission.needsSettings ? "前往设置" : "允许访问相机") {
                if permission.needsSettings {
                    permission.openAppSettings()
                } else {
                    permission.requestPermission()
                }
            }
            .buttonStyle(.borderedProminent)
            .tint(FlashColors.accent)
            .foregroundStyle(FlashColors.onAccent)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(FlashColors.background.ignoresSafeArea())
    }
}