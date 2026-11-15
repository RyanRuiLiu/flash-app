package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.xinghuo.remote.XinghuoEnvelope
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineBindRequest
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineBoundDto
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineListDto
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineSessionDto
import com.ryanliu.flash.xinghuo.remote.XinghuoOrderPreviewMintDto
import com.ryanliu.flash.xinghuo.remote.XinghuoOrderPreviewRequest
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException

/**
 * 截取模式支付链 token 提供者：绑定设备 → 按所选服务测算最优卡券 → 换发会话。
 *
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

        override suspend fun acquirePayToken(
            goodsId: String,
            shopId: String,
            skuId: String,
            skuPrice: String,
            deviceName: String,
        ): Result<String> =
            try {
                Result.success(runAcquisition(goodsId, shopId, skuId, skuPrice, deviceName))
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (error: SerializationException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            } catch (error: IllegalArgumentException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            }

        private suspend fun runAcquisition(
            goodsId: String,
            shopId: String,
            skuId: String,
            skuPrice: String,
            deviceName: String,
        ): String {
            val machines =
                authorized { remote.machineList() }
                    .requireData(XinghuoMachineListDto.serializer())
                    .list
            // 会话 token 与设备无绑定关系（实测跨机下单成功）；目标机未绑定时
            // 以无码形态自动绑定（星火前端同款兜底），绑定响应即含新条目 id。
            val boundId =
                machines.firstOrNull { item -> item.machineId == goodsId }?.id
                    ?: authorized {
                        remote.machineBind(
                            XinghuoMachineBindRequest(
                                name =
                                    deviceName.ifBlank {
                                        BIND_NAME_FALLBACK +
                                            goodsId.takeLast(
                                                4,
                                            )
                                    },
                                machineId = goodsId,
                                category = CATEGORY_WASHER,
                                shopId = shopId,
                                codeType = "",
                                codeValue = goodsId,
                            ),
                        )
                    }.requireData(XinghuoMachineBoundDto.serializer()).id
            val session =
                authorized { remote.machineSelect(boundId) }
                    .requireData(XinghuoMachineSessionDto.serializer())
            val minted =
                authorized {
                    remote.orderPreview(
                        XinghuoOrderPreviewRequest(
                            skuId = skuId,
                            amount = AMOUNT_SINGLE,
                            goodsId = goodsId,
                            shopId = shopId,
                            token = session.token,
                            price = skuPrice.toDoubleOrNull() ?: 0.0,
                        ),
                    )
                }.requireData(XinghuoOrderPreviewMintDto.serializer())
            return minted.token.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException(MINT_EMPTY_MESSAGE)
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
            const val BIND_NAME_FALLBACK = "洗衣机"
            const val CATEGORY_WASHER = "洗衣机"
            const val MINT_EMPTY_MESSAGE = "获取洗衣优惠失败，请重试"
            const val RELAUNCH_FAILED_MESSAGE = "星火助手登录失效，请重新登录"
            const val AMOUNT_SINGLE = "1"
        }
    }
