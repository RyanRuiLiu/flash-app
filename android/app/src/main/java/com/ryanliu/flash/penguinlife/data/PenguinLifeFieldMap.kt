package com.ryanliu.flash.penguinlife.data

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

    fun valueOf(key: String): String? = rowsByKey[key]
}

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

internal fun JsonObject.toInspectDocument(): PenguinLifeInspectDocument =
    PenguinLifeInspectDocument(PenguinLifeFieldMap(toFieldMapRows()))

/** 响应检视文档：根字段键值保序映射。 */
internal class PenguinLifeInspectDocument(
    val fieldMap: PenguinLifeFieldMap,
)
