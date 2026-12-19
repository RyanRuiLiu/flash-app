import SwiftUI
import UIKit

/// 未捕获 Objective-C 异常落本地日志后交给系统默认处理。
private func flashHandleUncaughtException(_ exception: NSException) {
    OperationTrace.event(
        logger: FlashLogger(name: "FlashApplication"),
        action: "app-crash",
        category: "process",
        outcome: "failure",
        message: "uncaught exception: \(exception.name.rawValue) \(exception.reason ?? "")"
    )
}

/// 应用代理：初始化依赖容器与日志，接管系统生命周期回调。
@MainActor
final class FlashAppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        NSSetUncaughtExceptionHandler(flashHandleUncaughtException)
        // 依赖容器初始化触发本地会话水合。
        _ = AppContainer.shared
        let info = Bundle.main.infoDictionary
        let versionName = info?["CFBundleShortVersionString"] as? String ?? ""
        let versionCode = info?["CFBundleVersion"] as? String ?? ""
        OperationTrace.event(
            logger: FlashLogger(name: "FlashApplication"),
            action: "app-start",
            category: "process",
            outcome: "success",
            message: "flash app started version=\(versionName)+\(versionCode)"
        )
        return true
    }
}

@main
struct FlashApp: App {
    @UIApplicationDelegateAdaptor(FlashAppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var router = FlashRouter(container: AppContainer.shared)
    private let logger = FlashLogger(name: "FlashApplication")

    var body: some Scene {
        WindowGroup {
            ZStack {
                FlashRootView(router: router)
                FlashToastOverlay()
            }
            .onOpenURL { url in
                let scheme = url.scheme?.lowercased()
                if scheme == "flash" {
                    _ = PenguinLifeAlipayGateway.shared.handleOpenURL(url)
                } else if scheme == ShowerAuthConfig.callbackScheme {
                    Task { @MainActor in
                        AppContainer.shared.showerAuthRepository.handleAuthorizationRedirect(url: url)
                    }
                }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .active:
                OperationTrace.event(
                    logger: logger,
                    action: "app-foreground",
                    category: "process",
                    outcome: nil,
                    message: "app entered foreground"
                )
                Task { @MainActor in
                    AppContainer.shared.showerForegroundWatcher.setForeground(true)
                }
            case .background:
                OperationTrace.event(
                    logger: logger,
                    action: "app-background",
                    category: "process",
                    outcome: nil,
                    message: "app entered background"
                )
                Task { @MainActor in
                    AppContainer.shared.showerForegroundWatcher.setForeground(false)
                }
            default:
                break
            }
        }
    }
}