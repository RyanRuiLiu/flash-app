import Foundation

/// WSS 消息与 REST 快照到领域模型的映射（仅识别 `door.update` 与 `device.update`）。
enum ShowerLiveMapping {
    static let typeDoorUpdate = "door.update"
    static let typeDeviceUpdate = "device.update"

    private static let logger = FlashLogger(name: "ShowerLiveMapping")

    static func parseObject(_ raw: String) -> [String: Any]? {
        guard let data = raw.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    static func messageType(_ message: [String: Any]) -> String {
        ShowerJsonSupport.string(message["type"]) ?? ""
    }

    /// 用载荷 `at` 校准 clockSkew（客户端秒 − 服务端秒）。
    static func calibrateClockSkew(
        _ message: [String: Any],
        clientNowSeconds: Double
    ) -> Double? {
        guard let serverSeconds = rfc3339ToEpochSeconds(payloadString(message, key: "at")) else {
            return nil
        }
        return clientNowSeconds - Double(serverSeconds)
    }

    /// 解析 `door.update` 载荷中的门列表；载荷或 `doors` 字段缺失返回 nil（不覆盖本地快照），显式空数组返回空列表。
    static func parseDoorUpdate(_ message: [String: Any]) -> [ShowerDoor]? {
        guard let payload = ShowerJsonSupport.object(message["payload"]),
              let doorsArray = ShowerJsonSupport.array(payload["doors"]) else {
            return nil
        }
        return parseDoors(doorsArray)
    }

    /// 解析 `device.update` 的在线标志；字段缺失时为 nil。
    static func parseDeviceUpdateOnline(_ message: [String: Any]) -> Bool? {
        let payload = ShowerJsonSupport.object(message["payload"])
        return ShowerJsonSupport.bool(payload?["online"])
    }

    /// 解析喷头数组：缺少 door_no 的元素忽略，按 doorNo 升序排列。
    static func parseDoors(_ doorsArray: [Any]?) -> [ShowerDoor] {
        guard let doorsArray else { return [] }
        var result: [ShowerDoor] = []
        result.reserveCapacity(doorsArray.count)
        for element in doorsArray {
            guard let object = ShowerJsonSupport.object(element) else { continue }
            guard let doorNo = ShowerJsonSupport.int(object["door_no"]) else { continue }
            let openTime = rfc3339ToEpochSeconds(ShowerJsonSupport.string(object["open_time"])) ?? 0
            let inTime = rfc3339ToEpochSeconds(ShowerJsonSupport.string(object["in_time"])) ?? 0
            let closeTime = rfc3339ToEpochSeconds(ShowerJsonSupport.string(object["close_time"])) ?? 0
            result.append(
                ShowerDoor(
                    doorNo: doorNo,
                    state: ShowerJsonSupport.string(object["state"]) ?? "free",
                    certno: ShowerJsonSupport.string(object["cert_no"]) ?? "",
                    openTime: openTime,
                    inTime: inTime,
                    closeTime: closeTime
                )
            )
        }
        return result.sorted { lhs, rhs in lhs.doorNo < rhs.doorNo }
    }

    /// RFC 3339 文本 → epoch 秒；空串与坏值返回 nil。
    static func rfc3339ToEpochSeconds(_ text: String?) -> Int64? {
        guard let text, !text.isEmpty else { return nil }
        let fractionalFormatter = ISO8601DateFormatter()
        fractionalFormatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let plainFormatter = ISO8601DateFormatter()
        plainFormatter.formatOptions = [.withInternetDateTime]
        if let date = fractionalFormatter.date(from: text) ?? plainFormatter.date(from: text) {
            return Int64(date.timeIntervalSince1970)
        }
        OperationTrace.failure(logger, nil, "WSS 时间解析失败 raw=\(text)")
        return nil
    }

    /// 从 `GET /api/v1/devices` 响应读取目标设备的在线标志；设备不存在返回 nil。
    static func parseDeviceOnline(_ raw: String, deviceId: String) -> Bool? {
        guard let data = raw.data(using: .utf8) else { return nil }
        let element: Any
        do {
            element = try JSONSerialization.jsonObject(with: data)
        } catch {
            OperationTrace.failure(logger, error, "浴室设备列表解析失败")
            return nil
        }
        guard let array = ShowerJsonSupport.array(element) else { return nil }
        for item in array {
            guard let object = ShowerJsonSupport.object(item) else { continue }
            if ShowerJsonSupport.string(object["device_id"]) == deviceId {
                return ShowerJsonSupport.bool(object["online"])
            }
        }
        return nil
    }

    /// 从 `GET /api/v1/doors` 响应解析喷头列表。
    static func parseDoorsResponse(_ raw: String) -> [ShowerDoor] {
        guard let data = raw.data(using: .utf8) else { return [] }
        let element: Any
        do {
            element = try JSONSerialization.jsonObject(with: data)
        } catch {
            OperationTrace.failure(logger, error, "浴室喷头列表解析失败")
            return []
        }
        return parseDoors(ShowerJsonSupport.array(element))
    }

    private static func payloadString(_ message: [String: Any], key: String) -> String? {
        let payload = ShowerJsonSupport.object(message["payload"])
        return ShowerJsonSupport.string(payload?[key])
    }
}