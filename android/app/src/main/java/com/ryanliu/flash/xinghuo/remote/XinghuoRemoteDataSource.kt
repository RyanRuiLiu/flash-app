package com.ryanliu.flash.xinghuo.remote

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

    /** 绑定（或幂等更新）常用设备，返回绑定条目。 */
    suspend fun machineBind(request: XinghuoMachineBindRequest): Result<XinghuoEnvelope> =
        call { api.machineBind(request) }

    private suspend fun call(block: suspend () -> XinghuoEnvelope): Result<XinghuoEnvelope> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            if (error.code() == XINGHUO_UNAUTHORIZED_CODE) {
                val message =
                    parseHttpErrorMessage(error) ?: XINGHUO_UNAUTHORIZED_MESSAGE
                Result.success(
                    XinghuoEnvelope(
                        code = XINGHUO_UNAUTHORIZED_CODE,
                        msg = message,
                        data = null,
                    ),
                )
            } else {
                Result.failure(error)
            }
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: SerializationException) {
            Result.failure(error)
        } catch (error: IllegalStateException) {
            Result.failure(error)
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        }

    private fun parseHttpErrorMessage(error: HttpException): String? =
        runCatching {
            val raw =
                error
                    .response()
                    ?.errorBody()
                    ?.string()
                    .orEmpty()
            val msg =
                XinghuoJson
                    .parseToJsonElement(raw)
                    .jsonObject["msg"]
                    ?.jsonPrimitive
                    ?.contentOrNull
                    ?.trim()
            msg?.takeIf { it.isNotEmpty() }
        }.getOrNull()

    private companion object {
        const val XINGHUO_UNAUTHORIZED_CODE = 401
        const val XINGHUO_UNAUTHORIZED_MESSAGE = "登录已失效"
    }
}
