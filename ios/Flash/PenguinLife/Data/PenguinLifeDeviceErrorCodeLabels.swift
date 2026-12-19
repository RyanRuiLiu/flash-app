import Foundation

/// 设备短标签常量（主页 metric 行与详情页设备区共用）。
let penguinLifeLabelIdle = "空闲"
let penguinLifeLabelInUse = "使用中"
let penguinLifeLabelReserved = "已预约"
let penguinLifeLabelTimeout = "超时"
let penguinLifeLabelUnbound = "未绑定"
let penguinLifeLabelDisabled = "已停用"
let penguinLifeLabelOffline = "离线"
let penguinLifeLabelFault = "故障"
let penguinLifeLabelAbnormal = "异常"

/// 设备错误码语义分类唯一码表：主页短标签与开阀拦截长文案都从分类派生。
enum PenguinLifeDeviceErrorCodeClass {
    /// 空码 / `0`；可开阀，不产生拦截文案。
    case idle
    /// 软占用：可能他人在用，也可能自己未结束的会话。
    case inUse
    case reserved
    case timeout
    case unbound
    case disabled
    case offline
    case faultContact
    case fault
    case abnormal

    var label: String {
        switch self {
        case .idle: return penguinLifeLabelIdle
        case .inUse: return penguinLifeLabelInUse
        case .reserved: return penguinLifeLabelReserved
        case .timeout: return penguinLifeLabelTimeout
        case .unbound: return penguinLifeLabelUnbound
        case .disabled: return penguinLifeLabelDisabled
        case .offline: return penguinLifeLabelOffline
        case .faultContact, .fault: return penguinLifeLabelFault
        case .abnormal: return penguinLifeLabelAbnormal
        }
    }

    var userMessage: String {
        switch self {
        case .idle: return ""
        case .inUse: return "设备工作中，请更换设备使用"
        case .reserved: return "设备被预约，请更换设备使用"
        case .timeout: return "设备连接超时，请重试"
        case .unbound: return "设备未绑定，请联系商家绑定后再使用"
        case .disabled: return "设备已停用，请联系商家处理"
        case .offline: return "设备离线，请检查设备是否通电，通电后约3分钟完成联网"
        case .faultContact: return "设备故障，请联系商家处理"
        case .fault, .abnormal: return "设备故障，请更换设备使用"
        }
    }
}

/// `deviceErrorCode` → 语义分类唯一入口。
func penguinLifeDeviceErrorCodeClass(_ deviceErrorCode: String?) -> PenguinLifeDeviceErrorCodeClass {
    let normalized = (deviceErrorCode ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    if normalized.isEmpty || normalized == "0" {
        return .idle
    }
    switch normalized {
    case "2", "4109":
        return .inUse
    case "7":
        return .reserved
    case "-100":
        return .timeout
    case "4000":
        return .unbound
    case "4111", "4112":
        return .disabled
    case "4204":
        return .offline
    case "4107":
        return .faultContact
    case "4103", "4110", "4201", "4202":
        return .fault
    default:
        return .abnormal
    }
}

/// 将 `goods/normal/details` 的 `deviceErrorCode` 精简为主页 metric 短文案；未知码返回「异常」。
func penguinLifeDeviceStatusLabel(_ deviceErrorCode: String?) -> String {
    penguinLifeDeviceErrorCodeClass(deviceErrorCode).label
}

/// 设备不可用时的用户文案：优先服务端原文，否则按错误码分类长文案。
func penguinLifeDeviceGoodsUserMessage(deviceErrorCode: String?, deviceErrorMsg: String?) -> String {
    let trimmedMsg = (deviceErrorMsg ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    if !trimmedMsg.isEmpty {
        return trimmedMsg
    }
    return penguinLifeDeviceErrorCodeClass(deviceErrorCode).userMessage
}