package com.ryanliu.flash.penguinlife.data

import com.ryanliu.flash.penguinlife.data.PenguinLifeShopOutlineSnapshot
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherAttachItem
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevice
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherSku
import com.ryanliu.flash.penguinlife.data.washer.toDomain
import com.ryanliu.flash.penguinlife.data.washer.toWasherDevice
import com.ryanliu.flash.penguinlife.data.washer.toWasherSku
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiConfig
import com.ryanliu.flash.penguinlife.remote.PenguinLifeApiEnvelope
import com.ryanliu.flash.penguinlife.remote.PenguinLifeError
import com.ryanliu.flash.penguinlife.remote.PenguinLifeGoodsDetailDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeGoodsSkuDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeJson
import com.ryanliu.flash.penguinlife.remote.PenguinLifeRemoteDataSource
import com.ryanliu.flash.penguinlife.remote.PenguinLifeScanV2Dto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeShopOutlineDto
import com.ryanliu.flash.penguinlife.remote.PenguinLifeWasherAttachItemDto
import com.ryanliu.flash.penguinlife.remote.decodeData
import kotlinx.serialization.builtins.ListSerializer

/** 设备域仓库契约：details / skus / 店铺轮廓 / 准入检查 / 后付渠道 / 洗衣机加载。公开因被公开的编排器（DispenseController）与协调器共同依赖。 */
interface PenguinLifeDeviceRepository {
    /** details 快照（个人流程不需要单飞去重：仅卡片管线顺序调用）。 */
    suspend fun fetchGoodsDetail(goodsId: String): Result<PenguinLifeGoodsDetailSnapshot>

    /** 扫码识别设备（`goods/scan/v2`）：请求键为二维码参数名（NQT/IMEI/SN）。 */
    suspend fun fetchScanV2(
        idTypeKey: String,
        idValue: String,
    ): Result<PenguinLifeScanV2Result>

    /** 洗衣机设备快照（`goods/normal/details`，categoryCode=00）。 */
    suspend fun fetchWasherDevice(goodsId: String): Result<PenguinLifeWasherDevice>

    /** 洗衣机 SKU 列表；列表为空按停用处理。 */
    suspend fun fetchWasherSkus(goodsId: String): Result<List<PenguinLifeWasherSku>>

    /** 附加商品列表（`goods/attachList/v3`）。 */
    suspend fun fetchWasherAttachItems(goodsId: String): Result<List<PenguinLifeWasherAttachItem>>

    /** 饮水 SKU 选型（`feature` 含「饮水」优先）；列表为空按停用处理。 */
    suspend fun fetchWaterSku(goodsId: String): Result<PenguinLifeGoodsSkuSnapshot>

    /** 店铺轮廓：开阀 risk 头的经纬度。 */
    suspend fun fetchShopOutline(
        orgId: Long,
        goodsId: String,
    ): Result<PenguinLifeShopOutlineSnapshot>

    /** 用户风控检查：data 布尔，true 表示风险用户。 */
    suspend fun checkUserIsRisk(): Result<Boolean>

    /** 下单定位检查：data 布尔，true 表示需要定位校验。 */
    suspend fun isCheckLocation(
        imei: String,
        orgId: Long,
    ): Result<Boolean>

    /** 后付渠道确认（列表空 / 缺 method 仍视为成功）。 */
    suspend fun fetchAfterPayChannels(
        imei: String,
        orgId: Long,
    ): Result<Unit>

    /** 添加后付渠道（method 固定走设备后付）。 */
    suspend fun addAfterPayChannel(method: Int): Result<Unit>
}

/** 设备域仓库实现。 */
internal class PenguinLifeDeviceRepositoryImpl(
    private val remote: PenguinLifeRemoteDataSource,
) : PenguinLifeDeviceRepository {
    /** details 快照（个人流程不需要单飞去重：仅卡片管线顺序调用）。 */
    override suspend fun fetchGoodsDetail(goodsId: String): Result<PenguinLifeGoodsDetailSnapshot> =
        remote
            .goodsNormalDetails(mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId))
            .mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeData<PenguinLifeGoodsDetailDto>().toGoodsDetailSnapshot()
            }

    /** 扫码识别设备（`goods/scan/v2`）：请求键为二维码参数名（NQT/IMEI/SN）。 */
    override suspend fun fetchScanV2(
        idTypeKey: String,
        idValue: String,
    ): Result<PenguinLifeScanV2Result> =
        remote
            .goodsScanV2(mapOf(idTypeKey to idValue))
            .mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeData<PenguinLifeScanV2Dto>().toScanV2Result()
            }

    /** 洗衣机设备快照（`goods/normal/details`，categoryCode=00）。 */
    override suspend fun fetchWasherDevice(goodsId: String): Result<PenguinLifeWasherDevice> =
        remote
            .goodsNormalDetails(mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId))
            .mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeData<PenguinLifeGoodsDetailDto>().toWasherDevice()
            }

    /** 洗衣机 SKU 列表；列表为空按停用处理。 */
    override suspend fun fetchWasherSkus(goodsId: String): Result<List<PenguinLifeWasherSku>> =
        remote
            .goodsNormalSkus(mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId))
            .mapCatching { envelope ->
                val data = requireData(envelope)
                val items =
                    PenguinLifeJson.decodeFromJsonElement(
                        ListSerializer(PenguinLifeGoodsSkuDto.serializer()),
                        data,
                    )
                if (items.isEmpty()) {
                    throw PenguinLifeError.Business(
                        code = EMPTY_WASHER_SKUS_CODE,
                        message = EMPTY_WASHER_SKUS_MSG,
                    )
                }
                items.map { sku -> sku.toWasherSku() }
            }

    /** 附加商品列表（`goods/attachList/v3`）。 */
    override suspend fun fetchWasherAttachItems(
        goodsId: String,
    ): Result<List<PenguinLifeWasherAttachItem>> =
        remote
            .goodsAttachListV3(mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId))
            .mapCatching { envelope ->
                val data = requireData(envelope)
                PenguinLifeJson
                    .decodeFromJsonElement(
                        ListSerializer(PenguinLifeWasherAttachItemDto.serializer()),
                        data,
                    ).map { item -> item.toDomain() }
            }

    /** 饮水 SKU 选型（`feature` 含「饮水」优先）；列表为空按停用处理。 */
    override suspend fun fetchWaterSku(goodsId: String): Result<PenguinLifeGoodsSkuSnapshot> =
        remote
            .goodsNormalSkus(mapOf(PenguinLifeApiConfig.FIELD_GOODS_ID to goodsId))
            .mapCatching { envelope ->
                val data = requireData(envelope)
                val items =
                    PenguinLifeJson.decodeFromJsonElement(
                        ListSerializer(PenguinLifeGoodsSkuDto.serializer()),
                        data,
                    )
                if (items.isEmpty()) {
                    throw PenguinLifeError.Business(
                        code = EMPTY_WATER_SKUS_CODE,
                        message = EMPTY_WATER_SKUS_MSG,
                    )
                }
                items.selectWaterSkuItem().toGoodsSkuSnapshot(goodsId = goodsId)
            }

    /** 店铺轮廓：开阀 risk 头的经纬度。 */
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
                envelope.decodeData<PenguinLifeShopOutlineDto>().toShopOutlineSnapshot()
            }

    /** 用户风控检查：data 布尔，true 表示风险用户。 */
    override suspend fun checkUserIsRisk(): Result<Boolean> =
        remote.checkUserIsRisk(emptyMap()).mapCatching { envelope ->
            envelope.requireSuccess()
            envelope.decodeBooleanData() ?: false
        }

    /** 下单定位检查：data 布尔，true 表示需要定位校验。 */
    override suspend fun isCheckLocation(
        imei: String,
        orgId: Long,
    ): Result<Boolean> =
        remote
            .isCheckLocation(
                mapOf(
                    PenguinLifeApiConfig.FIELD_CATEGORY_CODE to
                        PenguinLifeApiConfig.CATEGORY_CODE_WATER_DISPENSER,
                    PenguinLifeApiConfig.FIELD_IMEI_LOWER to imei,
                    PenguinLifeApiConfig.FIELD_ORG_ID to orgId.toString(),
                ),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
                envelope.decodeBooleanData() ?: false
            }

    /** 后付渠道确认（列表空 / 缺 method 仍视为成功）。 */
    override suspend fun fetchAfterPayChannels(
        imei: String,
        orgId: Long,
    ): Result<Unit> =
        remote
            .afterPay(
                mapOf(
                    PenguinLifeApiConfig.FIELD_IMEI_LOWER to imei,
                    PenguinLifeApiConfig.FIELD_USE_TICKET to "1",
                    PenguinLifeApiConfig.FIELD_SHOP_ID to orgId.toString(),
                    PenguinLifeApiConfig.FIELD_GOODS_CATEGORY to
                        PenguinLifeApiConfig.CATEGORY_CODE_WATER_DISPENSER,
                ),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
            }

    /** 添加后付渠道（method 固定走设备后付）。 */
    override suspend fun addAfterPayChannel(method: Int): Result<Unit> =
        remote
            .addUserAfterPayChannel(
                mapOf(PenguinLifeApiConfig.FIELD_METHOD to method.toString()),
            ).mapCatching { envelope ->
                envelope.requireSuccess()
            }

    private companion object {
        const val EMPTY_WATER_SKUS_CODE = 4111
        const val EMPTY_WATER_SKUS_MSG = "设备停用"
        const val EMPTY_WASHER_SKUS_CODE = 4111
        const val EMPTY_WASHER_SKUS_MSG = "设备停用"
    }
}

/** 信封 `data` 缺失时按业务失败处理。 */
internal fun requireData(envelope: PenguinLifeApiEnvelope) =
    envelope.data
        ?: throw PenguinLifeError.Business(envelope.code, envelope.msg.orEmpty())
