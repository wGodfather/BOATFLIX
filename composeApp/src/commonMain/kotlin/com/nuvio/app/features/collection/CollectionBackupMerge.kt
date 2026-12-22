package com.nuvio.app.features.collection

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

private val backupJson = Json { ignoreUnknownKeys = true }

/** Null when [element] is not a collection the collection import would accept. */
internal fun decodeBackupCollectionOrNull(element: JsonElement): Collection? =
    runCatching { backupJson.decodeFromJsonElement(Collection.serializer(), element) }
        .getOrNull()
        ?.takeIf { collection -> validateImportModel(listOf(collection)) == null }

/**
 * The collections of a backup that do not exist here yet, with their raw JSON. Collections have no change
 * time, so one with the same id is always kept as it is on this device.
 */
internal fun newBackupCollections(
    existing: List<Collection>,
    imported: JsonArray,
): Map<JsonElement, Collection> {
    val knownIds = existing.mapTo(mutableSetOf()) { collection -> collection.id }
    val added = linkedMapOf<JsonElement, Collection>()
    imported.forEach { element ->
        val collection = decodeBackupCollectionOrNull(element) ?: return@forEach
        if (knownIds.add(collection.id)) added[element] = collection
    }
    return added
}
