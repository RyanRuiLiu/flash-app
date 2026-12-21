import SwiftUI
import UIKit

/// 喷头 state 功能色：Tailwind 600（浅色）/ 400（深色）。
enum ShowerDoorStateColors {
    private static let lightByState: [String: UInt32] = [
        "free": 0x16A34A,
        "selected": 0x9333EA,
        "waiting": 0x2563EB,
        "bathing": 0xDA7D06,
        "paused": 0xEA580C,
        "repair": 0x6B7280,
        "disabled": 0x6B7280,
    ]

    private static let darkByState: [String: UInt32] = [
        "free": 0x4ADE80,
        "selected": 0xC084FC,
        "waiting": 0x60A5FA,
        "bathing": 0xFBC122,
        "paused": 0xFB923C,
        "repair": 0x9CA3AF,
        "disabled": 0x9CA3AF,
    ]

    static func color(state: String, darkTheme: Bool) -> Color {
        let table = darkTheme ? darkByState : lightByState
        return Color(uiColor: UIColor(showerRGB: table[state] ?? table["disabled"] ?? 0x6B7280))
    }

    /// 随系统浅深色解析的状态色。
    static func dynamicColor(state: String) -> Color {
        Color(
            uiColor: UIColor { traits in
                let table = traits.userInterfaceStyle == .dark ? darkByState : lightByState
                return UIColor(showerRGB: table[state] ?? table["disabled"] ?? 0x6B7280)
            }
        )
    }

    /// 延长服务待生效边框色（Material tertiary：浅 0x3F3F46 / 深 0xD4D4D8）。
    static var tertiary: Color {
        Color(
            uiColor: UIColor { traits in
                traits.userInterfaceStyle == .dark
                    ? UIColor(showerRGB: 0xD4D4D8)
                    : UIColor(showerRGB: 0x3F3F46)
            }
        )
    }
}

private extension UIColor {
    convenience init(showerRGB rgb: UInt32) {
        self.init(
            red: CGFloat((rgb >> 16) & 0xFF) / 255.0,
            green: CGFloat((rgb >> 8) & 0xFF) / 255.0,
            blue: CGFloat(rgb & 0xFF) / 255.0,
            alpha: 1.0
        )
    }
}

/// 内容槽相位（加载 / 文案 / 网格）。
enum ShowerStatusContentPhase: Equatable {
    case loading
    case message(String)
    case grid
}

/// 命令进行中的单格圆环展示文案片段。
enum ShowerDoorInFlightPresentation {
    static let inFlightContentDescriptionSuffix = "正在处理"
}

/// 单格圆环的完整视觉参数（门域事实 + 命令/水控叠加态）。
struct ShowerDoorCellVisual: Equatable {
    let stateColor: Color
    let progress: Double
    let legendLabel: String
    let assignedDuration: Int64
    let isMine: Bool
    let showWaterStroke: Bool
    let showIndeterminate: Bool
    let clickEnabled: Bool
    let contentDescription: String
}

/// 单格视觉推导（纯函数）。
enum ShowerDoorCellPresentation {
    static func resolveCell(
        door: ShowerDoor,
        serverNowSeconds: Int64,
        credentialPairs: [ShowerCredentialPair],
        pendingDoorNos: Set<Int>,
        waterPendingDoorNos: Set<Int>,
        waterBoardStatuses: [Int: Int],
        stateColor: Color
    ) -> ShowerDoorCellVisual {
        let isPending = pendingDoorNos.contains(door.doorNo)
        let isWaterPending = waterPendingDoorNos.contains(door.doorNo)
        let isMine = door.certno.trimmedNonBlank != nil
            && credentialPairs.contains { pair in pair.studentId == door.certno }
        let waterAuthorized = isWaterAuthorized(waterBoardStatuses[door.doorNo])
        let showWaterStroke = waterAuthorized
            && !isMine
            && !ShowerDoorClickActions.isOccupiedState(state: door.state)
        let legendLabel = ShowerDoorStatePresentation.legendLabel(state: door.state)
        let assignedDuration = ShowerDoorClickActions.assignedDurationSeconds(
            door: door,
            serverNowSeconds: serverNowSeconds
        )
        var description = "\(door.doorNo)号，\(legendLabel)"
        if ShowerDoorClickActions.showAssignedDuration(state: door.state) {
            description += "，分配"
            description += ShowerDoorClickActions.formatDuration(totalSeconds: assignedDuration)
        }
        if isPending || isWaterPending {
            description += "，"
            description += ShowerDoorInFlightPresentation.inFlightContentDescriptionSuffix
        }
        return ShowerDoorCellVisual(
            stateColor: stateColor,
            progress: ShowerDoorStatePresentation.progressFraction(door: door, serverNowSeconds: serverNowSeconds),
            legendLabel: legendLabel,
            assignedDuration: assignedDuration,
            isMine: isMine,
            showWaterStroke: showWaterStroke,
            showIndeterminate: isPending || isWaterPending,
            clickEnabled: !isPending && !isWaterPending,
            contentDescription: description
        )
    }
}

/// 状态槽相位与门格状态的纯函数展示规则。
enum ShowerDoorStatePresentation {
    /// UI 进度条满格对应的分配时长（秒）。
    static let displayCapSeconds: Int64 = 20 * 60

    static let failureMessage = "加载失败"
    static let deviceOfflineMessage = "设备离线"
    static let emptyDoorsMessage = "暂无喷头"

    static func resolveLoadingActive(
        isLiveRefreshInFlight: Bool,
        liveRefreshFailed: Bool,
        hasCompletedLiveRefresh: Bool
    ) -> Bool {
        isLiveRefreshInFlight || (!liveRefreshFailed && !hasCompletedLiveRefresh)
    }

    static func resolveContentPhase(
        liveRefreshFailed: Bool,
        hasCompletedLiveRefresh: Bool,
        isLiveRefreshInFlight: Bool,
        deviceOnline: Bool,
        doors: [ShowerDoor]
    ) -> ShowerStatusContentPhase {
        if resolveLoadingActive(
            isLiveRefreshInFlight: isLiveRefreshInFlight,
            liveRefreshFailed: liveRefreshFailed,
            hasCompletedLiveRefresh: hasCompletedLiveRefresh
        ) {
            return .loading
        }
        if liveRefreshFailed {
            return .message(failureMessage)
        }
        if !deviceOnline {
            return .message(deviceOfflineMessage)
        }
        if doors.isEmpty {
            return .message(emptyDoorsMessage)
        }
        return .grid
    }

    static func legendLabel(state: String) -> String {
        switch state {
        case "free": return "空闲"
        case "selected": return "已选"
        case "waiting": return "待开"
        case "bathing": return "淋浴"
        case "paused": return "暂停"
        case "repair": return "维修"
        case "disabled": return "停用"
        default: return state
        }
    }

    /// 圆环进度 [0, 1]；仅活跃态且 `open_time > 0` 时有值。
    static func progressFraction(door: ShowerDoor, serverNowSeconds: Int64) -> Double {
        if !ShowerDoorClickActions.showAssignedDuration(state: door.state) || door.openTime <= 0 {
            return 0
        }
        let elapsed = ShowerDoorClickActions.assignedDurationSeconds(door: door, serverNowSeconds: serverNowSeconds)
        let fraction = Double(elapsed) / Double(displayCapSeconds)
        return min(max(fraction, 0), 1)
    }
}