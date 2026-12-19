import SwiftUI

/// 应用路由：首页为根，设置 / 扫码 / 洗衣机详情入栈。
enum FlashRoute: Hashable {
    case settings
    case scan
    case washer(goodsId: String, deviceName: String)
}

/// 导航宿主状态：维护路由栈并记录导航日志。
@MainActor
final class FlashRouter: ObservableObject {
    @Published var path: [FlashRoute] = []
    let container: AppContainer
    private let logger = FlashLogger(name: "FlashNavHost")

    init(container: AppContainer) {
        self.container = container
    }

    func navigate(_ route: FlashRoute) {
        logRoute(route, message: "destination entered")
        path.append(route)
    }

    func back() {
        guard let removed = path.popLast() else { return }
        logRoute(removed, message: "destination exited")
    }

    /// 扫码成功后打开洗衣机页：弹掉扫码页，再推入洗衣机页。
    func openWasherFromScan(goodsId: String, deviceName: String) {
        var updated = path
        if let removed = updated.popLast() {
            logRoute(removed, message: "destination exited")
        }
        let route = FlashRoute.washer(goodsId: goodsId, deviceName: deviceName)
        updated.append(route)
        path = updated
        logRoute(route, message: "destination entered")
    }

    private func logRoute(_ route: FlashRoute, message: String) {
        let action: String
        switch route {
        case .settings:
            action = "nav-settings"
        case .scan:
            action = "nav-scan"
        case .washer:
            action = "nav-washer"
        }
        OperationTrace.event(
            logger: logger,
            action: action,
            category: "navigation",
            outcome: nil,
            message: message
        )
    }
}

/// 导航根视图：首页 + 各目的地页面装配。
struct FlashRootView: View {
    @ObservedObject var router: FlashRouter

    var body: some View {
        NavigationStack(path: $router.path) {
            HomeView(
                cardViewModel: router.container.washerCardViewModel,
                onNavigateToSettings: { router.navigate(.settings) },
                onNavigateToScan: { router.navigate(.scan) },
                onOpenWasher: { goodsId, deviceName in
                    router.navigate(.washer(goodsId: goodsId, deviceName: deviceName))
                }
            )
            .navigationDestination(for: FlashRoute.self) { route in
                destination(for: route)
            }
        }
        .tint(FlashColors.primary)
    }

    @ViewBuilder
    private func destination(for route: FlashRoute) -> some View {
        switch route {
        case .settings:
            SettingsView(
                onNavigateBack: { router.back() },
                viewModel: PenguinLifeSettingsViewModel(
                    sessionRepository: router.container.sessionRepository,
                    sessionHolder: router.container.sessionHolder,
                    devicePreferences: router.container.devicePreferences
                )
            )
        case .scan:
            PenguinLifeScanView(
                onBack: { router.back() },
                onOpenWasher: { goodsId, deviceName in
                    router.openWasherFromScan(goodsId: goodsId, deviceName: deviceName)
                },
                viewModel: PenguinLifeScanViewModel(
                    deviceRepository: router.container.deviceRepository
                )
            )
        case .washer(let goodsId, let deviceName):
            PenguinLifeWasherView(
                goodsId: goodsId,
                deviceName: deviceName,
                onNavigateBack: { router.back() },
                viewModel: PenguinLifeWasherViewModel(
                    coordinator: router.container.coordinator,
                    scannedStore: router.container.scannedStore
                )
            )
        }
    }
}