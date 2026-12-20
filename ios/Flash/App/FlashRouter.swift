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
    @Published var path: [FlashRoute] = [] {
        didSet {
            guard oldValue != path else { return }
            logPathTransition(from: oldValue, to: path)
        }
    }

    let container: AppContainer
    private let logger = FlashLogger(name: "FlashNavHost")

    init(container: AppContainer) {
        self.container = container
    }

    func navigate(_ route: FlashRoute) {
        path.append(route)
    }

    /// 扫码成功后打开洗衣机页：弹掉扫码页，再推入洗衣机页。
    func openWasherFromScan(goodsId: String, deviceName: String) {
        var updated = path
        _ = updated.popLast()
        updated.append(.washer(goodsId: goodsId, deviceName: deviceName))
        path = updated
    }

    /// 扫码识别饮水机后弹回首页：设备格开阀已由扫码页触发。
    func navigateHomeFromScan() {
        guard !path.isEmpty else { return }
        path.removeLast()
    }

    private func logPathTransition(from oldPath: [FlashRoute], to newPath: [FlashRoute]) {
        var commonCount = 0
        while commonCount < oldPath.count,
              commonCount < newPath.count,
              oldPath[commonCount] == newPath[commonCount] {
            commonCount += 1
        }
        for route in oldPath.dropFirst(commonCount).reversed() {
            logRoute(route, message: "destination exited")
        }
        for route in newPath.dropFirst(commonCount) {
            logRoute(route, message: "destination entered")
        }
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
                balanceCardViewModel: router.container.balanceCardViewModel,
                waterCardViewModel: router.container.waterCardViewModel,
                cardViewModel: router.container.washerCardViewModel,
                deviceControlViewModel: router.container.deviceControlViewModel,
                showerCardViewModel: router.container.showerStatusCardViewModel,
                isActive: router.path.isEmpty,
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
        .tint(FlashColors.accent)
    }

    @ViewBuilder
    private func destination(for route: FlashRoute) -> some View {
        switch route {
        case .settings:
            SettingsView(
                viewModel: PenguinLifeSettingsViewModel(
                    sessionRepository: router.container.sessionRepository,
                    sessionHolder: router.container.sessionHolder,
                    devicePreferences: router.container.devicePreferences,
                    waterRepository: router.container.waterRepository
                ),
                xinghuoSettingsViewModel: router.container.xinghuoSettingsViewModel,
                showerSettingsViewModel: router.container.showerSettingsViewModel
            )
        case .scan:
            PenguinLifeScanView(
                onOpenWasher: { goodsId, deviceName in
                    router.openWasherFromScan(goodsId: goodsId, deviceName: deviceName)
                },
                onNavigateHome: { router.navigateHomeFromScan() },
                viewModel: PenguinLifeScanViewModel(
                    deviceRepository: router.container.deviceRepository,
                    dispenseController: router.container.dispenseController,
                    devicePreferences: router.container.devicePreferences
                )
            )
        case .washer(let goodsId, let deviceName):
            PenguinLifeWasherView(
                goodsId: goodsId,
                deviceName: deviceName,
                viewModel: PenguinLifeWasherViewModel(
                    coordinator: router.container.coordinator,
                    scannedStore: router.container.scannedStore
                )
            )
        }
    }
}