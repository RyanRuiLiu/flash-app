package com.ryanliu.flash.xinghuo.data

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.core.washerpay.WasherPayTokenProvider
import com.ryanliu.flash.core.washerpay.WasherPayTokenSource
import com.ryanliu.flash.xinghuo.remote.XinghuoEnvelope
import com.ryanliu.flash.xinghuo.remote.XinghuoJson
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineBindRequest
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineBoundDto
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineItemDto
import com.ryanliu.flash.xinghuo.remote.XinghuoMachineSessionDto
import com.ryanliu.flash.xinghuo.remote.XinghuoRemoteDataSource
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("XinghuoWasherPayTokenProvider")

/**
 * 截取模式支付链 token 提供者：解析目标机绑定条目并逐个领取池会话 token。
 *
 * 目标机未绑定或绑定形态不可用（非 NQT/IMEI）时，以设备 IMEI 自动绑定
 * （绑定接口幂等：已绑条目为服务端更新，无重复条目），零预绑定亦可下单。
 * 条目解析只做一次，后续领取仅调 machine/select；星火会话失效（信封 401）
 * 时以已存账密自动重登一次后重试；失败 message 均为用户文案。
 */
@Singleton
class XinghuoWasherPayTokenProvider
    @Inject
    constructor(
        private val repository: XinghuoRepository,
        private val remote: XinghuoRemoteDataSource,
    ) : WasherPayTokenProvider {
        override fun isInterceptionEnabled(): Boolean = repository.settings.value.enabled

        override suspend fun prepareTokenSource(
            goodsId: String,
            imei: String?,
            orgId: String?,
            deviceName: String?,
        ): Result<WasherPayTokenSource> =
            try {
                Result.success(buildTokenSource(goodsId, imei, orgId, deviceName))
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (error: SerializationException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            } catch (error: IllegalArgumentException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            }

        /** 解析目标机绑定条目一次，返回可重复领取会话的源。 */
        private suspend fun buildTokenSource(
            goodsId: String,
            imei: String?,
            orgId: String?,
            deviceName: String?,
        ): WasherPayTokenSource {
            val boundEntryId =
                findBoundEntryId(goodsId)
                    ?: bindMachine(goodsId, imei, orgId, deviceName).id
            return WasherPayTokenSource { acquireSessionToken(boundEntryId) }
        }

        /** 以绑定条目领取一个池会话 token。 */
        private suspend fun acquireSessionToken(entryId: Long): Result<String> =
            try {
                val session =
                    authorized { remote.machineSelect(entryId) }
                        .requireData(XinghuoMachineSessionDto.serializer())
                val token =
                    session.token.takeIf { it.isNotBlank() }
                        ?: throw IllegalStateException(SESSION_EMPTY_MESSAGE)
                OperationTrace.subEvent(
                    log,
                    "xinghuo-machine-select",
                    "success",
                    "xinghuo machine session acquired entryId={}",
                    entryId,
                )
                Result.success(token)
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                Result.failure(error)
            } catch (error: SerializationException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            } catch (error: IllegalArgumentException) {
                Result.failure(IllegalStateException(error.xinghuoUserMessage()))
            }

        /** 清单中目标机且绑定形态可用（NQT/IMEI）的条目 id；不存在返回 null。 */
        private suspend fun findBoundEntryId(goodsId: String): Long? {
            val envelope = authorized { remote.machineList() }
            return parseMachineItems(envelope)
                .firstOrNull { item ->
                    item.machineId == goodsId && item.codeType in BINDABLE_CODE_TYPES
                }?.id
                .also { entryId ->
                    OperationTrace.subEvent(
                        log,
                        "xinghuo-machine-list",
                        if (entryId != null) "success" else null,
                        "xinghuo machine list goodsId={} boundEntryId={}",
                        goodsId,
                        entryId,
                    )
                }
        }

        /** 逐条容错解析清单：单条损坏只跳过该条，不影响其余可用绑定。 */
        private fun parseMachineItems(envelope: XinghuoEnvelope): List<XinghuoMachineItemDto> {
            val data = envelope.requireData(JsonElement.serializer()) as? JsonObject
            val list = data?.get("list") as? JsonArray
            return list.orEmpty().mapNotNull { element ->
                try {
                    XinghuoJson.decodeFromJsonElement(
                        XinghuoMachineItemDto.serializer(),
                        element,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: SerializationException) {
                    OperationTrace.subEvent(
                        log,
                        "xinghuo-machine-list-item",
                        "failure",
                        "xinghuo machine list item decode failed: {}",
                        error.message,
                    )
                    null
                } catch (error: IllegalArgumentException) {
                    OperationTrace.subEvent(
                        log,
                        "xinghuo-machine-list-item",
                        "failure",
                        "xinghuo machine list item decode failed: {}",
                        error.message,
                    )
                    null
                }
            }
        }

        /** 以 IMEI 形态绑定目标机（已绑条目为服务端幂等更新），返回绑定条目。 */
        private suspend fun bindMachine(
            goodsId: String,
            imei: String?,
            orgId: String?,
            deviceName: String?,
        ): XinghuoMachineBoundDto {
            val imeiValue =
                imei?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException(MISSING_IMEI_MESSAGE)
            return authorized {
                remote.machineBind(
                    XinghuoMachineBindRequest(
                        name =
                            deviceName
                                .orEmpty()
                                .ifBlank {
                                    BIND_NAME_FALLBACK +
                                        goodsId.takeLast(BIND_NAME_TAIL_LENGTH)
                                },
                        machineId = goodsId,
                        category = CATEGORY_WASHER,
                        shopId = orgId.orEmpty(),
                        codeType = CODE_TYPE_IMEI,
                        codeValue = imeiValue,
                    ),
                )
            }.requireData(XinghuoMachineBoundDto.serializer())
                .also { bound ->
                    OperationTrace.subEvent(
                        log,
                        "xinghuo-machine-bind",
                        "success",
                        "xinghuo machine bound goodsId={} entryId={}",
                        goodsId,
                        bound.id,
                    )
                }
        }

        /** 信封 401 时以已存账密重登一次后重试；业务失败以服务端文案抛出。 */
        private suspend fun authorized(
            block: suspend () -> Result<XinghuoEnvelope>,
        ): XinghuoEnvelope {
            val envelope = unwrapTransport(block())
            val final =
                if (envelope.isUnauthorized) {
                    repository.refreshSessionToken().fold(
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
            val BINDABLE_CODE_TYPES = setOf(CODE_TYPE_NQT, CODE_TYPE_IMEI)
            const val CODE_TYPE_NQT = "NQT"
            const val CODE_TYPE_IMEI = "IMEI"
            const val BIND_NAME_FALLBACK = "洗衣机"
            const val BIND_NAME_TAIL_LENGTH = 4
            const val CATEGORY_WASHER = "洗衣机"
            const val MISSING_IMEI_MESSAGE = "设备信息缺少 IMEI，无法自动绑定星火助手"
            const val SESSION_EMPTY_MESSAGE = "获取洗衣会话失败，请重试"
            const val RELAUNCH_FAILED_MESSAGE = "星火助手登录失效，请重新登录"
        }
    }
