package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.xinghuo.remote.XinghuoEnvelope
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineListDto
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineSessionDto
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException

/**
 * 截取模式支付链 token 提供者：从星火常用设备中选择目标机并领取会话 token。
 *
 * 目标机未在星火绑定或绑定缺少 NQT 码时快速失败，不发起选择请求。
 * 星火会话失效（信封 401）时以已存账密自动重登一次后重试；失败 message 均为用户文案。
 */
@Singleton
class XinghuoWasherPayTokenProvider
    @Inject
    constructor(
        private val repository: XinghuoRepository,
        private val remote: XinghuoRemoteDataSource,
    ) : WasherPayTokenProvider {
        override fun isInterceptionEnabled(): Boolean = repository.settings.value.enabled

        override suspend fun acquirePayToken(goodsId: String): Result<String> =
            try {
                Result.success(runAcquisition(goodsId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (error: SerializationException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            } catch (error: IllegalArgumentException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            }

        private suspend fun runAcquisition(goodsId: String): String {
            val machines =
                authorized { remote.machineList() }
                    .requireData(XinghuoMachineListDto.serializer())
                    .list
            val machine =
                machines.firstOrNull { item ->
                    item.machineId == goodsId && item.codeType == CODE_TYPE_NQT
                } ?: throw IllegalStateException(UNBOUND_MESSAGE)
            val session =
                authorized { remote.machineSelect(machine.id) }
                    .requireData(XinghuoMachineSessionDto.serializer())
            return session.token.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException(SESSION_EMPTY_MESSAGE)
        }

        /** 信封 401 时以已存账密重登一次后重试；业务失败以服务端文案抛出。 */
        private suspend fun authorized(
            block: suspend () -> Result<XinghuoEnvelope>,
        ): XinghuoEnvelope {
            val envelope = unwrapTransport(block())
            val final =
                if (envelope.isUnauthorized) {
                    repository.ensureSessionToken().fold(
                        onSuccess = { unwrapTransport(block()) },
                        onFailure = { error ->
                            throw IllegalStateException(
                                error.message ?: RELAUNCH_FAILED_MESSAGE,
                            )
                        },
                    )
                } else {
                    envelope
                }
            final.requireOk()
            return final
        }

        /** 传输失败统一转用户文案；业务失败（含 401）交由调用方判定。 */
        private suspend fun unwrapTransport(result: Result<XinghuoEnvelope>): XinghuoEnvelope =
            result.fold(
                onSuccess = { it },
                onFailure = { error -> throw IllegalStateException(error.xinghuoUserMessage()) },
            )

        private companion object {
            const val CODE_TYPE_NQT = "NQT"
            const val UNBOUND_MESSAGE = "该设备未在星火助手完成绑定，请先在星火助手绑定后重试"
            const val SESSION_EMPTY_MESSAGE = "获取洗衣会话失败，请重试"
            const val RELAUNCH_FAILED_MESSAGE = "星火助手登录失效，请重新登录"
        }
    }
