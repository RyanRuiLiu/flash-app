import Combine
import Foundation

/// 设备控制卡界面状态源：相位 / 提示。
@MainActor
final class PenguinLifeDeviceControlCardViewModel: ObservableObject {
    let controller: PenguinLifeDispenseController
    private let preferences: PenguinLifeDevicePreferences
    private var controllerCancellable: AnyCancellable?

    /// 设备清单（开发期配置）。
    let devices: [PenguinLifeDevice] = PenguinLifeDevices.all

    /// 扫一扫槽位：最近一次扫码放行的设备；nil = 未扫过。
    var scannedDevice: PenguinLifeDevice? { controller.scannedDevice }

    /// 各设备相位。
    var phases: [String: PenguinLifeDevicePhase] { controller.phases }

    init(
        controller: PenguinLifeDispenseController,
        preferences: PenguinLifeDevicePreferences
    ) {
        self.controller = controller
        self.preferences = preferences
        controllerCancellable = controller.objectWillChange.sink { [weak self] _ in
            self?.objectWillChange.send()
        }
    }

    /// 点击设备格：空闲开阀，出水中结算。
    func onDeviceTap(_ device: PenguinLifeDevice) {
        let phase = controller.phases[device.goodsId] ?? .idle
        if phase == .idle {
            controller.start(device: device, usePointsDiscount: preferences.usePointsDiscount)
        }
        if phase == .running {
            controller.stop(goodsId: device.goodsId)
        }
    }
}