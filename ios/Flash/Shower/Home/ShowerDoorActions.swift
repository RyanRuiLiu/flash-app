import Foundation

/// 喷头整格点击动作。
enum ShowerDoorClickAction: Equatable {
    case showUnconfiguredToast
    case allPairsBusy
    case assign(ShowerCredentialPair)
    case settle(ShowerCredentialPair)
    case release
    case none
}

/// 喷头整格点击决策与时长展示（纯函数）：账密对按添加顺序即优先级。
enum ShowerDoorClickActions {
    private static let minuteSeconds: Int64 = 60
    private static let activeStates: Set<String> = ["waiting", "bathing", "paused"]
    private static let assignableStates: Set<String> = ["free", "selected"]
    private static let releasableStates: Set<String> = ["paused", "waiting"]

    /// 占用喷头学号匹配已配置账密对时结算；未匹配的 paused / waiting 喷头补位释放，
    /// 释放权限与状态由服务端裁决。
    static func resolve(
        door: ShowerDoor,
        doors: [ShowerDoor],
        busyStudentIds: Set<String>,
        pairs: [ShowerCredentialPair],
        isConfigured: Bool,
        deviceOnline: Bool
    ) -> ShowerDoorClickAction {
        if assignableStates.contains(door.state) {
            if !isConfigured {
                return .showUnconfiguredToast
            }
            if !deviceOnline {
                return .none
            }
            if let pair = nextFreePair(doors: doors, busyStudentIds: busyStudentIds, pairs: pairs) {
                return .assign(pair)
            }
            return .allPairsBusy
        }
        if activeStates.contains(door.state), deviceOnline {
            if let pair = pairs.first(where: { $0.studentId == door.certno }) {
                return .settle(pair)
            }
            if releasableStates.contains(door.state) {
                return .release
            }
        }
        return .none
    }

    /// 优先级：第一个学号未占用（列表占用并上分配进行中）的账密对；全部占用返回 nil。
    private static func nextFreePair(
        doors: [ShowerDoor],
        busyStudentIds: Set<String>,
        pairs: [ShowerCredentialPair]
    ) -> ShowerCredentialPair? {
        pairs.first { pair in
            !busyStudentIds.contains(pair.studentId)
                && !doors.contains { candidate in
                    candidate.certno == pair.studentId && activeStates.contains(candidate.state)
                }
        }
    }

    static func showAssignedDuration(state: String) -> Bool {
        activeStates.contains(state)
    }

    /// 门域占用组：waiting / bathing / paused。
    static func isOccupiedState(state: String) -> Bool {
        activeStates.contains(state)
    }

    /// 时长读屏文案：达到一分钟按「X分Y秒」，否则「Y秒」。
    static func formatDuration(totalSeconds: Int64) -> String {
        if totalSeconds >= minuteSeconds {
            return "\(totalSeconds / minuteSeconds)分\(totalSeconds % minuteSeconds)秒"
        }
        return "\(totalSeconds)秒"
    }

    static func assignedDurationSeconds(door: ShowerDoor, serverNowSeconds: Int64) -> Int64 {
        if !showAssignedDuration(state: door.state) || door.openTime <= 0 {
            return 0
        }
        return max(serverNowSeconds - door.openTime, 0)
    }
}