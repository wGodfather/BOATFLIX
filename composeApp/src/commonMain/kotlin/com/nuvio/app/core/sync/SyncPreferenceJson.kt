package com.nuvio.app.core.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

private const val TYPE_KEY = "type"
private const val VALUE_KEY = "value"
private const val TYPE_STRING = "string"
private const val TYPE_BOOLEAN = "boolean"
private const val TYPE_INT = "int"
private const val TYPE_FLOAT = "float"
private const val TYPE_STRING_SET = "string_set"

internal fun encodeSyncString(value: String): JsonObject = buildJsonObject {
    put(TYPE_KEY, TYPE_STRING)
    put(VALUE_KEY, value)
}

internal fun encodeSyncBoolean(value: Boolean): JsonObject = buildJsonObject {
    put(TYPE_KEY, TYPE_BOOLEAN)
    put(VALUE_KEY, value)
}

internal fun encodeSyncInt(value: Int): JsonObject = buildJsonObject {
    put(TYPE_KEY, TYPE_INT)
    put(VALUE_KEY, value)
}

internal fun encodeSyncFloat(value: Float): JsonObject = buildJsonObject {
    put(TYPE_KEY, TYPE_FLOAT)
    put(VALUE_KEY, value)
}

internal fun encodeSyncStringSet(values: Set<String>): JsonObject = buildJsonObject {
    put(TYPE_KEY, TYPE_STRING_SET)
    put(VALUE_KEY, JsonArray(values.sorted().map(::JsonPrimitive)))
}

/** The `value` of a `{type,value}` entry when its type matches; null for a missing or wrongly shaped entry. */
private fun JsonObject.syncValue(key: String, type: String): JsonElement? =
    (get(key) as? JsonObject)
        ?.takeIf { (it[TYPE_KEY] as? JsonPrimitive)?.contentOrNull == type }
        ?.get(VALUE_KEY)

internal fun JsonObject.decodeSyncString(key: String): String? =
    (syncValue(key, TYPE_STRING) as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.decodeSyncBoolean(key: String): Boolean? =
    (syncValue(key, TYPE_BOOLEAN) as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.decodeSyncInt(key: String): Int? =
    (syncValue(key, TYPE_INT) as? JsonPrimitive)?.intOrNull

internal fun JsonObject.decodeSyncFloat(key: String): Float? =
    (syncValue(key, TYPE_FLOAT) as? JsonPrimitive)?.floatOrNull

internal fun JsonObject.decodeSyncStringSet(key: String): Set<String>? =
    (syncValue(key, TYPE_STRING_SET) as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
        ?.filter(String::isNotBlank)
        ?.toSet()

/** True when [key] is absent, or present as a `{type,value}` entry with a known type. */
internal fun JsonObject.isWellFormedSyncEntry(key: String): Boolean {
    val entry = get(key) ?: return true
    val type = ((entry as? JsonObject)?.get(TYPE_KEY) as? JsonPrimitive)?.contentOrNull ?: return false
    val value = entry[VALUE_KEY] ?: return false
    return when (type) {
        TYPE_STRING, TYPE_BOOLEAN, TYPE_INT, TYPE_FLOAT -> value is JsonPrimitive
        TYPE_STRING_SET -> value is JsonArray && value.all { it is JsonPrimitive }
        else -> false
    }
}
