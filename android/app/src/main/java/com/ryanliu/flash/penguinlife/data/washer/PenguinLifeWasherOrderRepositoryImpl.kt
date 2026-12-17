package com.ryanliu.flash.penguinlife.data.washer

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot
import com.ryanliu.flash.penguinlife.data.toShopOutlineSnapshot
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeOrderRisk
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.PenguinLifeShopOutlineDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeTokenOverride
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherCombineDetailDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherCreateDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherHealthDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherOrderDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherPayChannelDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherPayDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherPrePayDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherPreviewDto
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.builtins.ListSerializer
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("PenguinLifeWasherOrderRepositoryImpl")

/** 洗衣机订单/支付 HTTP 命令。 */
@Suppress("TooManyFunctions")
@Singleton
internal class PenguinLifeWasherOrderRepositoryImpl
    @Inject
    constructor(
        private val remote: PenguinLifeRemoteDataSource,
    ) : PenguinLifeWasherOrderRepository {
        override suspend fun preview(
            itemsJson: String,
            promotionsJson: String,
            isAutoSelectPromotion: String,
            forbiddenPromotionsJson: String,
            payToken: String?,
        ): Result<PenguinLifeWasherPreview> =
            remote
                .tradePreviewV4(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_PROMOTIONS to promotionsJson,
                        PenguinLifeApiConfig.FIELD_ITEMS to itemsJson,
                        PenguinLifeApiConfig.FIELD_IS_AUTO_SELECT_PROMOTION to
                            isAutoSelectPromotion,
                        PenguinLifeApiConfig.FIELD_FORBIDDEN_PROMOTIONS to
                            forbiddenPromotionsJson,
                    ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.requireData(PenguinLifeWasherPreviewDto.serializer()).toDomain()
                }

        override suspend fun fetchPayChannels(
            imei: String,
            goodsId: String,
            payPrice: String,
            orgId: String,
            combineOrderStatus: Boolean,
            payToken: String?,
        ): Result<List<PenguinLifeWasherPayChannel>> =
            remote
                .payChannelPrePay(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_IMEI_LOWER to imei,
                        PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId,
                        PenguinLifeApiConfig.FIELD_HIT_AD to "0",
                        PenguinLifeApiConfig.FIELD_PAY_PRICE to payPrice,
                        PenguinLifeApiConfig.FIELD_USE_TICKET to "0",
                        PenguinLifeApiConfig.FIELD_SHOP_ID to orgId,
                        PenguinLifeApiConfig.FIELD_COMBINE_ORDER_STATUS to
                            combineOrderStatus.toString(),
                        PenguinLifeApiConfig.FIELD_CONFIRM_SELECTED_STATUS to "false",
                    ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope
                        .requireData(ListSerializer(PenguinLifeWasherPayChannelDto.serializer()))
                        .map { channel -> channel.toPayChannel() }
                }

        override suspend fun fetchAgainPayChannels(
            orderNo: String,
            shopId: String,
            payToken: String?,
        ): Result<List<PenguinLifeWasherPayChannel>> =
            remote
                .payChannelAgainPay(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo,
                        PenguinLifeApiConfig.FIELD_CONFIRM_SELECTED_STATUS to "false",
                        PenguinLifeApiConfig.FIELD_SHOP_ID to shopId,
                    ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope
                        .requireData(ListSerializer(PenguinLifeWasherPayChannelDto.serializer()))
                        .map { channel -> channel.toPayChannel() }
                }

        override suspend fun checkDevice(goodsId: String): Result<PenguinLifeWasherHealth> =
            remote
                .tradeCheckDeviceStatus(
                    mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.requireData(PenguinLifeWasherHealthDto.serializer()).toHealth()
                }

        override suspend fun syncMachine(msgId: String): Result<Boolean> =
            remote
                .machineSync(
                    mapOf(PenguinLifeApiConfig.FIELD_MSG_ID to msgId),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.decodeBooleanData() ?: false
                }

        override suspend fun checkLocation(
            imei: String,
            orgId: String,
        ): Result<Boolean> =
            remote
                .isCheckLocation(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_CATEGORY_CODE to
                            PenguinLifeApiConfig.CATEGORY_CODE_WASHER,
                        PenguinLifeApiConfig.FIELD_IMEI_LOWER to imei,
                        PenguinLifeApiConfig.FIELD_ORG_ID to orgId,
                    ),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.decodeBooleanData() ?: false
                }

        override suspend fun createOrder(
            imei: String,
            categoryCode: String,
            lat: String,
            lng: String,
            itemsJson: String,
            promotionsJson: String,
            payToken: String?,
        ): Result<PenguinLifeWasherCreatedOrder> =
            remote
                .tradeCreate(
                    fields =
                        mapOf(
                            PenguinLifeApiConfig.FIELD_PROMOTIONS to promotionsJson,
                            PenguinLifeApiConfig.FIELD_ITEMS to itemsJson,
                        ),
                    risk =
                        PenguinLifeOrderRisk(
                            imei = imei,
                            lat = lat,
                            lng = lng,
                            categoryCode = categoryCode,
                        ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope
                        .requireData(
                            PenguinLifeWasherCreateDto.serializer(),
                        ).toWasherCreatedOrder()
                }

        override suspend fun prepay(
            orderNo: String,
            payType: String,
            againFlag: String,
            payToken: String?,
        ): Result<PenguinLifeWasherPrePay> =
            remote
                .payUnifyPrepay(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo,
                        PenguinLifeApiConfig.FIELD_PAY_TYPE to payType,
                        PenguinLifeApiConfig.FIELD_AGAIN_FLAG to againFlag,
                    ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.requireData(PenguinLifeWasherPrePayDto.serializer()).toPrePay()
                }

        override suspend fun payWithBalance(
            orderNo: String,
            payToken: String?,
        ): Result<Unit> =
            remote
                .payUnifyPay(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo,
                        PenguinLifeApiConfig.FIELD_PAY_TYPE to
                            PenguinLifeWasherPayMethod.Balance.payType,
                    ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    val pay =
                        envelope.requireData(PenguinLifeWasherPayDto.serializer())
                    check(pay.orderId != BALANCE_PAY_FAILED_ORDER_ID) { "余额支付失败" }
                }

        override suspend fun payStatus(
            orderNo: String,
            payType: String,
            payToken: String?,
        ): Result<Boolean> =
            remote
                .orderPayStatus(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo,
                        PenguinLifeApiConfig.FIELD_PAY_TYPE to payType,
                    ),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.decodeBooleanData() ?: false
                }

        override suspend fun deviceIsStart(
            orderNo: String,
            payToken: String?,
        ): Result<Boolean> =
            remote
                .machineDeviceIsStart(
                    mapOf(PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.decodeBooleanData() ?: false
                }

        override suspend fun fetchOrderDetail(
            orderId: String,
            payToken: String?,
        ): Result<PenguinLifeWasherOrderSnapshot> =
            remote
                .orderDetail(
                    mapOf(PenguinLifeApiConfig.FIELD_ORDER_ID to orderId),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope.requireData(PenguinLifeWasherOrderDto.serializer()).toOrderSnapshot()
                }

        override suspend fun fetchWasherStatusOrders(
            pageSize: String,
            displayTag: String,
        ): Result<List<PenguinLifeWasherOrderListItem>> =
            remote
                .orderList(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_PAGE to ORDER_LIST_PAGE,
                        PenguinLifeApiConfig.FIELD_PAGE_SIZE to pageSize,
                        PenguinLifeApiConfig.FIELD_ORDER_STATUS to ORDER_STATUS_PAID_QUERY,
                        PenguinLifeApiConfig.FIELD_DISPLAY_TAG to displayTag,
                    ),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    parseWasherOrderListItems(envelope.data)
                }

        override suspend fun fetchShopOutline(
            orgId: Long,
            goodsId: String,
        ): Result<PenguinLifeShopOutlineSnapshot> =
            remote
                .shopOutlineV2(
                    mapOf(
                        PenguinLifeApiConfig.FIELD_ORG_ID to orgId.toString(),
                        PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId,
                    ),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope
                        .requireData(
                            PenguinLifeShopOutlineDto.serializer(),
                        ).toShopOutlineSnapshot()
                }

        override suspend fun fetchCombineDetail(
            combineNo: String,
            payToken: String?,
        ): Result<PenguinLifeWasherCombineDetail> =
            remote
                .tradeCombineDetail(
                    mapOf(PenguinLifeApiConfig.FIELD_COMBINE_NO to combineNo),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    envelope
                        .requireData(
                            PenguinLifeWasherCombineDetailDto.serializer(),
                        ).toCombineDetail(combineNo)
                }

        override suspend fun fetchFaultSolution(
            orderNo: String,
            payToken: String?,
        ): String? =
            remote
                .tradeDeviceFindFault(
                    mapOf(PenguinLifeApiConfig.FIELD_ORDER_NO to orderNo),
                    tokenOverride = payToken?.let(::PenguinLifeTokenOverride),
                ).mapCatching { envelope ->
                    envelope.requireSuccess()
                    val fault =
                        envelope
                            .requireData(PenguinLifeWasherDeviceFaultDto.serializer())
                    // 官方语义：ifFault 判定故障，展示 faultDesc 原文（如「门锁异常」）。
                    if (fault.ifFault == true) {
                        fault.faultDesc?.takeIf { it.isNotBlank() }
                            ?: PenguinLifeWasherSessionCopy.WASHER_FAULT
                    } else {
                        null
                    }
                }.onFailure { error -> OperationTrace.failure(log, error, "故障查询获取失败") }
                .getOrNull()

        private companion object {
            const val ORDER_LIST_PAGE = "1"
            const val ORDER_STATUS_PAID_QUERY = "500"
            const val BALANCE_PAY_FAILED_ORDER_ID = "-1"
        }
    }
