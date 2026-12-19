import Foundation

/// 星火助手远端数据源：端点薄封装。
///
/// 统一职责：传输错误包装（非取消异常统一转为 `Result.failure`，含非 2xx 响应与解析异常）。
final class XinghuoRemoteDataSource {
    private let api: XinghuoApiClient

    init(api: XinghuoApiClient) {
        self.api = api
    }

    /// 账密登录换取会话。
    func login(account: String, password: String) async -> Result<XinghuoEnvelope, Error> {
        await call { try await api.login(account: account, password: password) }
    }

    /// 常用设备清单。
    func machineList() async -> Result<XinghuoEnvelope, Error> {
        await call { try await api.machineList() }
    }

    /// 唤醒绑定设备，换取会话对象。
    func machineSelect(id: Int64) async -> Result<XinghuoEnvelope, Error> {
        await call { try await api.machineSelect(id: id) }
    }

    /// 绑定（或幂等更新）常用设备，返回绑定条目。
    func machineBind(request: XinghuoMachineBindRequest) async -> Result<XinghuoEnvelope, Error> {
        await call { try await api.machineBind(request: request) }
    }

    private func call(_ block: () async throws -> XinghuoEnvelope) async -> Result<XinghuoEnvelope, Error> {
        do {
            return .success(try await block())
        } catch is CancellationError {
            return .failure(CancellationError())
        } catch {
            return .failure(error)
        }
    }
}