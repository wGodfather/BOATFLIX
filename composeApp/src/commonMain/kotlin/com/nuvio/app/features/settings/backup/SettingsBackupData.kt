package com.nuvio.app.features.settings.backup

import com.nuvio.app.features.collection.decodeBackupCollectionOrNull
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The part of a backup that is not settings (format version 2): library, history, progress, collections
 * and addon addresses of one profile. Everything here is pure so it can be unit tested.
 */

/** Longer lists are cut to the newest entries on export and refused on import. */
internal const val SETTINGS_BACKUP_MAX_ITEMS = 20_000
internal const val SETTINGS_BACKUP_MAX_ADDONS = 500
internal const val SETTINGS_BACKUP_MAX_COLLECTIONS = 1_000

/** Leaves room for the envelope around a collection within [SETTINGS_BACKUP_MAX_JSON_DEPTH]. */
private const val MAX_COLLECTION_JSON_DEPTH = 24

@Serializable
internal data class SettingsBackupAddon(
    val url: String,
    val name: String? = null,
    val enabled: Boolean = true,
)

@Serializable
internal data class SettingsBackupData(
    val library: List<LibraryItem> = emptyList(),
    val watched: List<WatchedItem> = emptyList(),
    @SerialName("watch_progress") val watchProgress: List<WatchProgressEntry> = emptyList(),
    val collections: JsonArray = JsonArray(emptyList()),
    val addons: List<SettingsBackupAddon> = emptyList(),
    @SerialName("plugin_repositories") val pluginRepositories: List<String> = emptyList(),
    /** How many addon and plugin addresses were left out because they may hold a personal key. */
    @SerialName("left_out_addresses") val leftOutAddresses: Int = 0,
)

/** Counts shown to the user: what a file holds, or what a restore added or updated. */
internal data class SettingsBackupSummary(
    val library: Int = 0,
    val watched: Int = 0,
    val watchProgress: Int = 0,
    val collections: Int = 0,
    val addons: Int = 0,
    val pluginRepositories: Int = 0,
    val leftOutAddresses: Int = 0,
    /** Addons and plugin repositories of the file that could not be installed. */
    val failedAddresses: Int = 0,
)

internal fun SettingsBackupData.summary(): SettingsBackupSummary = SettingsBackupSummary(
    library = library.size,
    watched = watched.size,
    watchProgress = watchProgress.size,
    collections = collections.size,
    addons = addons.size,
    pluginRepositories = pluginRepositories.size,
    leftOutAddresses = leftOutAddresses,
)

private val dataJson = Json { ignoreUnknownKeys = true }

internal fun encodeSettingsBackupData(data: SettingsBackupData): JsonElement =
    dataJson.encodeToJsonElement(SettingsBackupData.serializer(), sanitizeDataForBackup(data))

/** Null when any part has the wrong shape or an impossible value: such a file is damaged as a whole. */
internal fun decodeSettingsBackupData(element: JsonElement): SettingsBackupData? {
    if (element !is JsonObject) return null
    val data = runCatching { dataJson.decodeFromJsonElement(SettingsBackupData.serializer(), element) }.getOrNull()
        ?: return null
    if (!data.isWellFormed()) return null
    return sanitizeDataForBackup(data)
}

private fun SettingsBackupData.isWellFormed(): Boolean =
    library.size <= SETTINGS_BACKUP_MAX_ITEMS &&
        watched.size <= SETTINGS_BACKUP_MAX_ITEMS &&
        watchProgress.size <= SETTINGS_BACKUP_MAX_ITEMS &&
        collections.size <= SETTINGS_BACKUP_MAX_COLLECTIONS &&
        addons.size <= SETTINGS_BACKUP_MAX_ADDONS &&
        pluginRepositories.size <= SETTINGS_BACKUP_MAX_ADDONS &&
        leftOutAddresses >= 0 &&
        library.all(LibraryItem::isWellFormed) &&
        watched.all(WatchedItem::isWellFormed) &&
        watchProgress.all(WatchProgressEntry::isWellFormed) &&
        collections.all { decodeBackupCollectionOrNull(it) != null }

private fun LibraryItem.isWellFormed(): Boolean =
    id.isNotBlank() && type.isNotBlank() && savedAtEpochMs >= 0L

private fun WatchedItem.isWellFormed(): Boolean =
    id.isNotBlank() && type.isNotBlank() && markedAtEpochMs >= 0L

private fun WatchProgressEntry.isWellFormed(): Boolean =
    parentMetaId.isNotBlank() &&
        videoId.isNotBlank() &&
        lastPositionMs >= 0L &&
        durationMs >= 0L &&
        lastUpdatedEpochMs >= 0L

/**
 * Keeps what another device can use. Device-only entries (files opened by path or address), stream
 * addresses and every link that may hold a personal key are dropped; an item only loses that link.
 * [privateHosts] are hosts whose links hold a key of this user (see [isShareableLink]).
 */
internal fun sanitizeDataForBackup(
    data: SettingsBackupData,
    privateHosts: Set<String> = emptySet(),
): SettingsBackupData {
    fun link(url: String?): String? = url?.takeIf { isShareableLink(it, privateHosts) }

    val addons = data.addons.filter { isShareableAddonUrl(it.url) }
    val pluginRepositories = data.pluginRepositories.filter(::isShareableAddonUrl)
    return SettingsBackupData(
        library = data.library
            .filter { it.isWellFormed() && isPortableContentId(it.id) }
            .sortedByDescending(LibraryItem::savedAtEpochMs)
            .take(SETTINGS_BACKUP_MAX_ITEMS)
            .map { item ->
                item.copy(
                    // The custom poster service may have replaced the original poster.
                    poster = link(item.rawPosterUrl ?: item.poster),
                    rawPosterUrl = null,
                    banner = link(item.banner),
                    logo = link(item.logo),
                    landscapePoster = link(item.landscapePoster),
                    addonBaseUrl = item.addonBaseUrl?.takeIf(::isShareableAddonUrl),
                    // List membership belongs to a tracker account, not to this device.
                    listKeys = emptySet(),
                    traktRank = null,
                    listRanks = emptyMap(),
                    trackingSourceUrl = link(item.trackingSourceUrl),
                )
            },
        watched = data.watched
            .filter { it.isWellFormed() && isPortableContentId(it.id) }
            .sortedByDescending(WatchedItem::markedAtEpochMs)
            .take(SETTINGS_BACKUP_MAX_ITEMS)
            .map { item ->
                item.copy(
                    poster = link(item.poster),
                    videoId = item.videoId?.takeIf(::isPortableContentId),
                    trackingSourceUrl = link(item.trackingSourceUrl),
                )
            },
        watchProgress = data.watchProgress
            // An impossible position or length must not cost the whole entry.
            .map { entry ->
                entry.copy(
                    lastPositionMs = entry.lastPositionMs.coerceAtLeast(0L),
                    durationMs = entry.durationMs.coerceAtLeast(0L),
                )
            }
            .filter { it.isWellFormed() && isPortableContentId(it.parentMetaId) && isPortableContentId(it.videoId) }
            .sortedByDescending(WatchProgressEntry::lastUpdatedEpochMs)
            .take(SETTINGS_BACKUP_MAX_ITEMS)
            .map { entry ->
                entry.copy(
                    logo = link(entry.logo),
                    poster = link(entry.poster),
                    background = link(entry.background),
                    episodeThumbnail = link(entry.episodeThumbnail),
                    // Holds the addon address, settings included.
                    providerAddonId = entry.providerAddonId?.takeIf(::isPortableContentId),
                    lastStreamTitle = null,
                    lastStreamSubtitle = null,
                    lastSourceUrl = null,
                    progressPercent = entry.progressPercent?.takeIf { it.isFinite() },
                    trackingSourceUrl = link(entry.trackingSourceUrl),
                    // Can be a key of the account's server; the other device finds its own.
                    progressKey = null,
                )
            },
        collections = JsonArray(
            data.collections
                .filter { !it.exceedsJsonDepth(MAX_COLLECTION_JSON_DEPTH) }
                .map { it.withoutCredentialKeys().withoutPrivateLinks(privateHosts) }
                .filter { decodeBackupCollectionOrNull(it) != null }
                .take(SETTINGS_BACKUP_MAX_COLLECTIONS),
        ),
        addons = addons.take(SETTINGS_BACKUP_MAX_ADDONS),
        pluginRepositories = pluginRepositories.take(SETTINGS_BACKUP_MAX_ADDONS),
        leftOutAddresses = data.leftOutAddresses +
            (data.addons.size - addons.size) +
            (data.pluginRepositories.size - pluginRepositories.size),
    )
}

/** Image and video links of a collection are stored under keys ending in "Url". */
private fun JsonElement.withoutPrivateLinks(privateHosts: Set<String>): JsonElement = when (this) {
    is JsonObject -> JsonObject(
        filterNot { (key, value) ->
            key.endsWith("url", ignoreCase = true) &&
                value is JsonPrimitive && value.isString &&
                !isShareableLink(value.content, privateHosts)
        }.mapValues { (_, value) -> value.withoutPrivateLinks(privateHosts) },
    )
    is JsonArray -> JsonArray(map { it.withoutPrivateLinks(privateHosts) })
    else -> this
}
