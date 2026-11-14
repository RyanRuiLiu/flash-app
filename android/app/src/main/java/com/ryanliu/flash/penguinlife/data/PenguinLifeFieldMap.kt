package com.ryanliu.flash.penguinlife.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 弱 schema 字段映射：按原始键保序保留响应键值，null 与空串区分。
 */
internal class PenguinLifeFieldMap(
    rows: List<Pair<String, String?>>,
) {
    private val rowsByKey: Map<String, String?> = rows.associate { it }

    private val orderedKeys: List<String> = rows.map { it.first }

    val keys: List<String>
        get() = orderedKeys

    fun valueOf(key: String): String? = rowsByKey[key]

    operator fun contains(key: String): Boolean = rowsByKey.containsKey(key)
}

/** 完整响应检视文档：根字段 + 嵌套对象 + 嵌套数组。 */
internal class PenguinLifeInspectDocument(
    val fieldMap: PenguinLifeFieldMap,
    val nestedObjects: Map<String, JsonObject>,
    val nestedArrays: Map<String, List<JsonObject>>,
)

private fun JsonObject.toFieldMapRows(): List<Pair<String, String?>> =
    entries.map { (key, element) ->
        val value =
            when (element) {
                is JsonNull -> null
                is JsonPrimitive -> element.content
                else -> element.toString()
            }
        key to value
    }

internal fun JsonObject.toInspectDocument(
    nestedObjectKeys: Set<String> = emptySet(),
    nestedArrayKeys: Set<String> = emptySet(),
): PenguinLifeInspectDocument {
    val nestedObjects =
        nestedObjectKeys
            .filter { contains(it) }
            .associateWith { key -> this[key] as JsonObject }
    val nestedArrays =
        nestedArrayKeys
            .filter { contains(it) }
            .associateWith { key ->
                (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
            }
    val objectKeys = nestedObjects.keys + nestedArrays.keys
    val rootRows = toFieldMapRows().filter { it.first !in objectKeys }
    return PenguinLifeInspectDocument(PenguinLifeFieldMap(rootRows), nestedObjects, nestedArrays)
}

/**
 * 响应键目录：已知键分组，仅用于分组标签；不用于静默丢弃未知键。
 */
internal object PenguinLifeFieldKeys {
    val USER_INFO_KEYS =
        listOf(
            "autoId",
            "id",
            "userName",
            "sex",
            "gender",
            "birthday",
            "phone",
            "headImageId",
            "balance",
            "unCompleteOrders",
            "hasVip",
            "registerTime",
            "newBirthday",
            "vocation",
            "vocationId",
            "hasCertificate",
            "name",
            "schoolName",
            "schoolId",
            "studentNo",
            "enrolTime",
            "collegeName",
            "major",
            "ifSchoolAuth",
            "starCount",
            "fansCount",
            "circleCount",
            "provinceCode",
            "provinceName",
            "realName",
            "idCardNo",
            "ifCompleteCommunityInfo",
        )

    val BALANCE_KEYS =
        listOf(
            "autoId",
            "id",
            "shopId",
            "balance",
            "shopTokenCoinSet",
            "tokenCoin",
            "integral",
            "integralAmount",
            "cumulateIntegral",
            "cumulateAmount",
            "cumulateRemark",
        )

    val ORDER_ITEM_KEYS =
        listOf(
            "orderType",
            "orderStatus",
            "createTime",
            "activeTime",
            "beginTime",
            "completeTime",
            "finishTime",
            "refundTime",
            "markPrice",
            "payPrice",
            "paymentDiscountPrice",
            "discountPrice",
            "discountType",
            "tokenCoinDiscount",
            "voucherPrice",
            "payType",
            "payTypeName",
            "payTime",
            "markMinutes",
            "markUnit",
            "addMinutes",
            "shopName",
            "shopAddress",
            "shopId",
            "shopAutoId",
            "operatorPhone",
            "provinceId",
            "cityId",
            "districtId",
            "machineName",
            "machineId",
            "machineFunctionName",
            "machineFunctionId",
            "machineType",
            "machineCommunicationType",
            "machineCollected",
            "parentTypeId",
            "imei",
            "id",
            "orderId",
            "orderNo",
            "combineNo",
            "alipayOrderNo",
            "customFlag",
            "isBluetooth",
            "isHidden",
            "drink",
            "showBcm",
            "showStart",
            "commissionTrade",
            "support",
            "handStart",
            "userId",
        )

    val WATER_DETAIL_KEYS =
        listOf(
            "waterUseType",
            "originalValue",
            "waterUseValueDesc",
        )
}
