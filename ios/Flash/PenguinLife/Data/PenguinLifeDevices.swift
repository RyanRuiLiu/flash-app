import Foundation

/// 个人设备条目：goodsId 为胖乖生活商品 id，name 为展示名。
struct PenguinLifeDevice: Hashable {
    let goodsId: String
    let name: String
}

/// 个人设备清单：开发期配置，无运行时自定义。
enum PenguinLifeDevices {
    static let all: [PenguinLifeDevice] = [
        PenguinLifeDevice(goodsId: "1100953315", name: "28-2左"),
        PenguinLifeDevice(goodsId: "1100953318", name: "28-2中"),
        PenguinLifeDevice(goodsId: "1100953319", name: "28-2右"),
    ]
}