package com.ryanliu.flash.shower.data.source.remote

import com.ryanliu.flash.core.logging.OperationTrace
import com.ryanliu.flash.shower.data.ShowerDoor
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("ShowerLiveMapping")

/** WSS 消息映射（仅认 `door.update` / `device.update`）。 */
@Suppress("TooManyFunctions")
internal object ShowerLiveMapping {
    /** 喷头现态整体推送。 */
    const val TYPE_DOOR_UPDATE = "door.update"

    /** 设备在场/名称变化。 */
    const val TYPE_DEVICE_UPDATE = "device.update"

    private val json = ShowerJson

    fun parseObject(raw: String): JsonObject? =
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()

    fun messageType(message: JsonObject): String =
        message["type"]?.jsonPrimitive?.contentOrNull.orEmpty()

    /** 用载荷 `at` 校准 clockSkew（客户端秒 − 服务端秒）。 */
    fun calibrateClockSkew(
        message: JsonObject,
        clientNowSeconds: Double,
    ): Double? {
        val serverSeconds = rfc3339ToEpochSeconds(payloadAt(message)) ?: return null
        return clientNowSeconds - serverSeconds
    }

    /** 解析 `door.update` 的载荷门列表；载荷或 doors 字段缺失返回 null（忽略该消息）。 */
    fun parseDoorUpdate(message: JsonObject): List<ShowerDoor>? {
        val doorsArray = payload(message)?.get("doors") as? JsonArray ?: return null
        return parseDoors(doorsArray)
    }

    /** 解析 `device.update` 的在线标志；字段缺失时为 null。 */
    fun parseDeviceUpdateOnline(message: JsonObject): Boolean? =
        payload(message)?.get("online")?.jsonPrimitive?.booleanOrNull

    /** 解析喷头数组。 */
    fun parseDoors(doorsArray: JsonArray?): List<ShowerDoor> {
        if (doorsArray == null) {
            return emptyList()
        }
        return doorsArray
            .mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val doorNo = obj["door_no"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                ShowerDoor(
                    doorNo = doorNo,
                    state = obj["state"]?.jsonPrimitive?.contentOrNull ?: "free",
                    certno = obj["cert_no"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    openTime = rfc3339ToEpochSeconds(obj.stringOrNull("open_time")) ?: 0L,
                    inTime = rfc3339ToEpochSeconds(obj.stringOrNull("in_time")) ?: 0L,
                    closeTime = rfc3339ToEpochSeconds(obj.stringOrNull("close_time")) ?: 0L,
                )
            }.sortedBy { door -> door.doorNo }
    }

    /** RFC 3339 → epoch 秒；空串与坏值返回 null。 */
    fun rfc3339ToEpochSeconds(text: String?): Long? {
        if (text.isNullOrEmpty()) {
            return null
        }
        return runCatching { Instant.parse(text).epochSecond }
            .onFailure { error -> OperationTrace.failure(log, error, "WSS 时间解析失败 raw={}", text) }
            .getOrNull()
    }

    /** 从 `GET /api/v1/devices` 响应读取目标设备的在线标志；设备不存在返回 null。 */
    fun parseDeviceOnline(
        raw: String,
        deviceId: String,
    ): Boolean? {
        val element =
            runCatching { json.parseToJsonElement(raw) }
                .onFailure { error -> OperationTrace.failure(log, error, "浴室设备列表解析失败") }
                .getOrNull() ?: return null
        return (element as? JsonArray)
            ?.mapNotNull { item -> item as? JsonObject }
            ?.firstOrNull { item -> item.stringOrNull("device_id") == deviceId }
            ?.get("online")
            ?.jsonPrimitive
            ?.booleanOrNull
    }

    /** 从 `GET /api/v1/doors` 响应解析喷头列表。 */
    fun parseDoorsResponse(raw: String): List<ShowerDoor> {
        val element =
            runCatching { json.parseToJsonElement(raw) }
                .onFailure { error -> OperationTrace.failure(log, error, "浴室喷头列表解析失败") }
                .getOrNull()
        return parseDoors(element as? JsonArray)
    }

    private fun payload(message: JsonObject): JsonObject? = message["payload"]?.jsonObject

    private fun payloadAt(message: JsonObject): String? = payload(message).stringOrNull("at")

    private fun JsonObject?.stringOrNull(key: String): String? =
        this?.get(key)?.jsonPrimitive?.contentOrNull
}
