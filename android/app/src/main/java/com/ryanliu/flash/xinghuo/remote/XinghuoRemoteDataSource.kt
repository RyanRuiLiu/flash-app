package com.ryanliu.flash.xinghuo.remote

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * 星火助手远端数据源：Retrofit 端点薄封装。
 *
 * 统一职责：传输错误包装（所有非取消异常 → [Result.failure]，含 Retrofit 对
 * 非 2xx 的 HttpException 与解析异常）。
 */
class XinghuoRemoteDataSource(
    private val api: XinghuoApiService,
) {
    /** 账密登录换取会话。 */
    suspend fun login(
        account: String,
        password: String,
    ): Result<XinghuoEnvelope> =
        call { api.login(XinghuoLoginRequest(account = account, password = password)) }

    /** 常用设备清单。 */
    suspend fun machineList(): Result<XinghuoEnvelope> = call { api.machineList() }

    /** 唤醒绑定设备，换取会话对象。 */
    suspend fun machineSelect(id: Long): Result<XinghuoEnvelope> =
        call { api.machineSelect(XinghuoMachineSelectRequest(id = id)) }

    /** 绑定常用设备，返回新条目 id。 */
    suspend fun machineBind(request: XinghuoMachineBindRequest): Result<XinghuoEnvelope> =
        call { api.machineBind(request) }

    /** 按会话测算所选服务的最优卡券，换发会话 token。 */
    suspend fun orderPreview(request: XinghuoOrderPreviewRequest): Result<XinghuoEnvelope> =
        call { api.orderPreview(request) }

    private suspend fun call(block: suspend () -> XinghuoEnvelope): Result<XinghuoEnvelope> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            Result.failure(error)
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: SerializationException) {
            Result.failure(error)
        } catch (error: IllegalStateException) {
            Result.failure(error)
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        }
}
