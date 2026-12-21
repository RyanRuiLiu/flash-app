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
    let onBack: () -> Void
    let onOpenWasher: (String, String) -> Void
    let onNavigateHome: () -> Void
    private let logger = FlashLogger(name: "PenguinLifeScanScreen")
    @StateObject private var viewModel: PenguinLifeScanViewModel
    @StateObject private var permission = PenguinLifeScanPermissionModel()
    @StateObject private var camera = PenguinLifeScanCameraController()

    init(
        onBack: @escaping () -> Void,
        onOpenWasher: @escaping (_ goodsId: String, _ deviceName: String) -> Void,
        onNavigateHome: @escaping () -> Void,
        viewModel: @autoclosure @escaping () -> PenguinLifeScanViewModel
    ) {
        self.onBack = onBack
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
        VStack(spacing: 0) {
            FlashTopBar(title: "扫一扫", onBack: onBack)
            ZStack {
                FlashColors.surfaceContainer
                if permission.granted {
                    PenguinLifeScanCameraPreviewView(controller: camera)
                    if !camera.streaming {
                        ProgressView()
                            .tint(.white)
                    }
                    VStack {
                        HStack {
                            Spacer()
                            if camera.hasFlashUnit {
                                Button {
                                    camera.toggleTorch()
                                } label: {
                                    Image(systemName: camera.torchOn ? "flashlight.on.fill" : "flashlight.off.fill")
                                        .font(.system(size: 22))
                                        .foregroundStyle(Color.white)
                                        .frame(width: 44, height: 44)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel(
                                    camera.torchOn
                                        ? PenguinLifeScanScreenCopy.torchOnContentDescription
                                        : PenguinLifeScanScreenCopy.torchOffContentDescription
                                )
                            }
                        }
                        Spacer()
                    }
                    .padding(FlashTokens.spacingLarge)
                    VStack {
                        Spacer()
                        Text(overlayMessage)
                            .font(FlashTypography.titleMedium)
                            .foregroundStyle(Color.white)
                            .multilineTextAlignment(.center)
                            .padding(FlashTokens.spacingLarge)
                            .frame(maxWidth: .infinity)
                            .accessibilityLabel(overlayMessage)
                    }
                } else {
                    Button {
                        if permission.needsSettings {
                            permission.openAppSettings()
                        } else {
                            permission.requestPermission()
                        }
                    } label: {
                        Text(overlayMessage)
                            .font(FlashTypography.titleMedium)
                            .foregroundStyle(FlashColors.onSurface)
                            .multilineTextAlignment(.center)
                            .padding(FlashTokens.spacingLarge)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(overlayMessage)
                }
            }
        }
        .background(FlashColors.surfaceContainer.ignoresSafeArea(edges: .bottom))
        .toolbar(.hidden, for: .navigationBar)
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
}