import Combine
import Foundation

/// 浴室主页用户消息总线（Toast 通道）。
final class ShowerHomeMessageBus {
    private let subject = PassthroughSubject<String, Never>()

    /// 对外消息流；空白文案静默丢弃。
    var publisher: AnyPublisher<String, Never> {
        subject.eraseToAnyPublisher()
    }

    func post(_ text: String) {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        subject.send(trimmed)
    }
}