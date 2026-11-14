package com.ryanliu.flash.penguinlife.remote

import com.ryanliu.flash.penguinlife.session.PenguinLifeSessionHolder
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/**
 * 胖乖生活远端数据源：Retrofit 端点薄封装。
 *
 * 统一职责：body token 自动附加（调用方已传不覆盖）与传输错误包装（所有非取消
 * 异常 → [Result.failure]，含 Retrofit 对非 2xx 的 HttpException 与解析异常）。
 */
class PenguinLifeRemoteDataSource(
    private val api: PenguinLifeApiService,
    private val sessionHolder: PenguinLifeSessionHolder,
) {
    suspend fun sendCode(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.sendCode(withToken(fields)) }

    suspend fun needCaptcha(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.needCaptcha(withToken(fields)) }

    suspend fun userReg(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userReg(withToken(fields)) }

    suspend fun userInfo(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userInfo(withToken(fields)) }

    suspend fun userBalance(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userBalance(withToken(fields)) }

    suspend fun userRelease(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.userRelease(withToken(fields)) }

    suspend fun orderList(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.orderList(withToken(fields)) }

    suspend fun orderDetail(fields: Map<String, String>): Result<PenguinLifeApiEnvelope> =
        call { api.orderDetail(withToken(fields)) }

    private suspend fun call(
        block: suspend () -> PenguinLifeApiEnvelope,
    ): Result<PenguinLifeApiEnvelope> =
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

    private fun withToken(fields: Map<String, String>): Map<String, String> {
        val token = sessionHolder.session.token
        return if (token.isNotBlank() && PenguinLifeApiConfig.HEADER_TOKEN !in fields) {
            fields + (PenguinLifeApiConfig.HEADER_TOKEN to token)
        } else {
            fields
        }
    }
}
