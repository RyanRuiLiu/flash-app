import Combine
import Foundation

/// 应用内一次性提示通道：各 ViewModel 发送文案，界面顶层浮层消费并自动消退。
@MainActor
final class FlashToastCenter: ObservableObject {
    static let shared = FlashToastCenter()

    struct Toast: Identifiable, Equatable {
        let id = UUID()
        let message: String
    }

    @Published private(set) var toast: Toast?
    private var dismissTask: Task<Void, Never>?

    private init() {}

    func show(_ message: String) {
        let trimmed = message.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        toast = Toast(message: trimmed)
        dismissTask?.cancel()
        dismissTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            guard !Task.isCancelled else { return }
            self?.toast = nil
        }
    }
}