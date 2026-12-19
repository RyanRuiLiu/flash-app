import Foundation

/// 解析服务端 `yyyy-MM-dd HH:mm:ss` 完成时间为 epoch millis。
func penguinLifeWasherParseCompleteTime(_ raw: String?) -> Int64? {
    guard let raw else { return nil }
    let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
    guard !trimmed.isEmpty else { return nil }
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
    formatter.timeZone = TimeZone.current
    guard let date = formatter.date(from: trimmed) else { return nil }
    return Int64(date.timeIntervalSince1970 * 1000)
}

/// 本地倒计时文案 `mm:ss`；无完成时间返回 nil，已到期返回 `00:00`。
func penguinLifeWasherRemainingText(
    completeTimeEpochMs: Int64?,
    nowEpochMs: Int64
) -> String? {
    guard let completeTimeEpochMs else { return nil }
    let totalSeconds = max(0, completeTimeEpochMs - nowEpochMs) / 1_000
    let minutes = totalSeconds / 60
    let seconds = totalSeconds % 60
    return String(format: "%02lld:%02lld", minutes, seconds)
}

/// 当前 epoch 毫秒。
func penguinLifeNowEpochMs() -> Int64 {
    Int64(Date().timeIntervalSince1970 * 1000)
}