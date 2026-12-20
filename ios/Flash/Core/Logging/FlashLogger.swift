import Foundation

/// 本地 JSON 日志级别；`log.level_value` 与 Logback 取值保持一致。
enum FlashLogLevel: String, Sendable {
    case debug = "DEBUG"
    case info = "INFO"
    case warn = "WARN"
    case error = "ERROR"

    var value: Int {
        switch self {
        case .debug: return 10000
        case .info: return 20000
        case .warn: return 30000
        case .error: return 40000
        }
    }
}

/// 日志记录快照：仅在调用线程采集字段，时间格式化与 JSON 序列化在日志队列完成。
struct FlashLogRecord: Sendable {
    let date: Date
    let message: String
    let loggerName: String
    let threadName: String
    let level: FlashLogLevel
    let traceId: String?
    let eventCategory: String?
    let eventAction: String?
    let eventOutcome: String?
    let errorMessage: String?
    let stackTrace: String?

    func jsonObject(timestamp: String) -> [String: Any] {
        var record: [String: Any] = [
            "service.name": "flash",
            "@timestamp": timestamp,
            "@version": "1",
            "message": message,
            "logger_name": loggerName,
            "thread_name": threadName,
            "log.level": level.rawValue,
            "log.level_value": level.value,
        ]
        if let traceId { record["trace.id"] = traceId }
        if let eventCategory { record["event.category"] = eventCategory }
        if let eventAction { record["event.action"] = eventAction }
        if let eventOutcome { record["event.outcome"] = eventOutcome }
        if let errorMessage { record["error.message"] = errorMessage }
        if let stackTrace { record["error.stack_trace"] = stackTrace }
        return record
    }
}

/// 本地 JSON 日志写入器：写入应用私有目录 `Flash/logs/flash.log`，
/// 单文件超过 100 MB 轮转为归档文件，保留 30 天、总量上限 1 GB。
final class FlashLogSink {
    static let shared = FlashLogSink()

    private let queue = DispatchQueue(label: "com.ryanliu.flash.log-sink", qos: .utility)
    private let fileManager = FileManager.default
    private let logDirectory: URL
    private let logFileURL: URL
    private var fileHandle: FileHandle?
    private var currentFileSize: UInt64 = 0

    private init() {
        let base =
            fileManager.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fileManager.temporaryDirectory
        logDirectory = base.appendingPathComponent("Flash/logs", isDirectory: true)
        logFileURL = logDirectory.appendingPathComponent("flash.log")
        try? fileManager.createDirectory(at: logDirectory, withIntermediateDirectories: true)
        openFile()
    }

    /// ISO-8601 毫秒时间戳，用于 `@timestamp` 字段。
    static func timestamp(_ date: Date = Date()) -> String {
        timestampFormatter.string(from: date)
    }

    /// 追加一条日志记录；调用线程仅提交快照，序列化与写盘在日志队列执行。
    func append(_ record: FlashLogRecord) {
        queue.async { [weak self] in
            self?.writeRecord(record)
        }
    }

    private func writeRecord(_ record: FlashLogRecord) {
        let object = record.jsonObject(timestamp: Self.timestamp(record.date))
        guard
            let data = try? JSONSerialization.data(withJSONObject: object, options: [.sortedKeys]),
            var line = String(data: data, encoding: .utf8)
        else {
            return
        }
        line += "\n"
        guard let lineData = line.data(using: .utf8) else { return }
        write(lineData)
    }

    private func write(_ data: Data) {
        rotateIfNeeded()
        if fileHandle == nil {
            openFile()
        }
        guard let handle = fileHandle else { return }
        do {
            try handle.seekToEnd()
            try handle.write(contentsOf: data)
            currentFileSize += UInt64(data.count)
        } catch {
            fileHandle = nil
        }
    }

    private func openFile() {
        if !fileManager.fileExists(atPath: logFileURL.path) {
            fileManager.createFile(atPath: logFileURL.path, contents: nil)
        }
        fileHandle = try? FileHandle(forWritingTo: logFileURL)
        let attributes = try? fileManager.attributesOfItem(atPath: logFileURL.path)
        currentFileSize = (attributes?[.size] as? NSNumber)?.uint64Value ?? 0
    }

    private func rotateIfNeeded() {
        guard currentFileSize >= Self.maxFileSizeBytes else { return }
        try? fileHandle?.close()
        fileHandle = nil
        let stamp = Self.archiveTimestampFormatter.string(from: Date())
        var archiveName = "flash.\(stamp).log"
        var archiveURL = logDirectory.appendingPathComponent(archiveName)
        var sequence = 1
        while fileManager.fileExists(atPath: archiveURL.path) {
            archiveName = "flash.\(stamp)-\(sequence).log"
            archiveURL = logDirectory.appendingPathComponent(archiveName)
            sequence += 1
        }
        try? fileManager.moveItem(at: logFileURL, to: archiveURL)
        openFile()
        pruneArchives()
    }

    private func pruneArchives() {
        guard let urls = try? fileManager.contentsOfDirectory(at: logDirectory, includingPropertiesForKeys: nil) else {
            return
        }
        let activeName = logFileURL.lastPathComponent
        let archives =
            urls
            .filter {
                let name = $0.lastPathComponent
                return name != activeName && $0.pathExtension == "log" && name.hasPrefix("flash.")
            }
            .sorted { $0.lastPathComponent < $1.lastPathComponent }
        let cutoff = Date().addingTimeInterval(-Self.retentionSeconds)
        var remaining: [URL] = []
        for url in archives {
            let modified = (try? fileManager.attributesOfItem(atPath: url.path)[.modificationDate]) as? Date
            if let modified, modified < cutoff {
                try? fileManager.removeItem(at: url)
            } else {
                remaining.append(url)
            }
        }
        var totalSize = remaining.reduce(UInt64(0)) { partial, url in
            let size = (try? fileManager.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.uint64Value ?? 0
            return partial + size
        }
        for url in remaining {
            guard totalSize > Self.totalSizeCapBytes else { break }
            let size = (try? fileManager.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.uint64Value ?? 0
            try? fileManager.removeItem(at: url)
            totalSize = totalSize > size ? totalSize - size : 0
        }
    }

    private static let timestampFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ss.SSSXXX"
        formatter.timeZone = TimeZone.current
        return formatter
    }()

    private static let archiveTimestampFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyyMMdd-HHmmss"
        return formatter
    }()

    private static let maxFileSizeBytes: UInt64 = 100 * 1024 * 1024
    private static let totalSizeCapBytes: UInt64 = 1024 * 1024 * 1024
    private static let retentionSeconds: TimeInterval = 30 * 24 * 60 * 60
}

/// 业务日志入口：输出 ECS 字段的 JSON 行，业务事件经 `OperationTrace` 自动附加 trace 与事件字段。
struct FlashLogger {
    let name: String

    func debug(_ message: String) {
        write(.debug, message)
    }

    func info(_ message: String) {
        write(.info, message)
    }

    func warn(_ message: String, error: Error? = nil) {
        write(.warn, message, error: error)
    }

    private func write(_ level: FlashLogLevel, _ message: String, error: Error? = nil) {
        let context = OperationTrace.recorder?.snapshot()
        let errorMessage = error.map { OperationTrace.describe($0) } ?? context?.errorMessage
        let record = FlashLogRecord(
            date: Date(),
            message: message,
            loggerName: name,
            threadName: Self.threadName(),
            level: level,
            traceId: context?.traceId,
            eventCategory: context?.category,
            eventAction: context?.action,
            eventOutcome: context?.outcome,
            errorMessage: errorMessage,
            stackTrace: error == nil ? nil : Thread.callStackSymbols.joined(separator: "\n")
        )
        FlashLogSink.shared.append(record)
    }

    private static func threadName() -> String {
        if Thread.isMainThread { return "main" }
        if let name = Thread.current.name, !name.isEmpty { return name }
        return "background"
    }
}