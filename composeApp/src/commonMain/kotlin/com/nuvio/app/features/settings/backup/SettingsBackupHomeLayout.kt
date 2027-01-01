package com.nuvio.app.features.settings.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * The Home layout (order, names and visibility of the catalogs) as HomeCatalogSettingsRepository stores it:
 * an object with a few switches and a list of `items`, one per catalog, each with the `key` of its catalog.
 */

internal const val HOME_LAYOUT_FEATURE_KEY = "home_catalog_settings_payload"

private const val KEY_ITEMS = "items"
private const val KEY_CATALOG = "key"

private fun parseHomeLayout(payload: String): JsonObject? =
    runCatching { Json.parseToJsonElement(payload) }.getOrNull() as? JsonObject

private fun JsonObject.items(): List<JsonElement> = (this[KEY_ITEMS] as? JsonArray).orEmpty()

private fun JsonElement.catalogKey(): String? =
    ((this as? JsonObject)?.get(KEY_CATALOG) as? JsonPrimitive)?.contentOrNull

/** Empty when there is no layout. A catalog whose key holds an address is left out: the address may hold a personal key. */
internal fun homeLayoutForBackup(payload: String): String {
    val layout = parseHomeLayout(payload) ?: return ""
    val items = layout.items().filter { item -> item.catalogKey()?.let { "://" !in it } == true }
    return JsonObject(layout + (KEY_ITEMS to JsonArray(items))).toString()
}

/** The layout of the backup, plus the catalogs that exist only on this device. */
internal fun mergeHomeLayouts(current: String, backup: String): String {
    val restored = parseHomeLayout(backup) ?: return current
    val restoredKeys = restored.items().mapNotNull { it.catalogKey() }.toSet()
    val onlyHere = parseHomeLayout(current)?.items().orEmpty().filter { it.catalogKey() !in restoredKeys }
    return JsonObject(restored + (KEY_ITEMS to JsonArray(restored.items() + onlyHere))).toString()
}
