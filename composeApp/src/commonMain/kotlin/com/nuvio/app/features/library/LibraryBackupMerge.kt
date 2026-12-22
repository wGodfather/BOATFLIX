package com.nuvio.app.features.library

import com.nuvio.app.features.library.sync.LibrarySyncKey

internal class LibraryBackupPrevious(
    val item: LibraryItem?,
    val pendingUpsertKey: LibrarySyncKey?,
    val pendingDeleteKey: LibrarySyncKey?,
)

internal class LibraryBackupApplication(
    val snapshot: LibraryLocalSnapshot,
    val applied: Map<String, LibraryItem>,
    val previous: Map<String, LibraryBackupPrevious>,
)

/**
 * The items a backup adds to or replaces in the local library, by [libraryItemKey]. An existing item is
 * replaced only by one saved later, so restoring the same backup again changes nothing.
 */
internal fun libraryBackupChanges(
    localByKey: Map<String, LibraryItem>,
    imported: Collection<LibraryItem>,
): Map<String, LibraryItem> {
    val changes = linkedMapOf<String, LibraryItem>()
    imported.forEach { item ->
        val key = libraryItemKey(item.id, item.type)
        val current = changes[key] ?: localByKey[key]
        when {
            current == null -> changes[key] = item
            item.savedAtEpochMs > current.savedAtEpochMs -> changes[key] = item.withMissingDetailsFrom(current)
        }
    }
    return changes
}

/** A backup leaves out links that may hold a personal key; the local copy may still have them. */
private fun LibraryItem.withMissingDetailsFrom(current: LibraryItem): LibraryItem = copy(
    id = current.id,
    type = current.type,
    poster = poster ?: current.poster,
    rawPosterUrl = if (poster == null) current.rawPosterUrl else rawPosterUrl,
    banner = banner ?: current.banner,
    logo = logo ?: current.logo,
    landscapePoster = landscapePoster ?: current.landscapePoster,
    addonBaseUrl = addonBaseUrl ?: current.addonBaseUrl,
    listKeys = listKeys.ifEmpty { current.listKeys },
    traktRank = traktRank ?: current.traktRank,
    listRanks = listRanks.ifEmpty { current.listRanks },
    trackingSourceUrl = trackingSourceUrl ?: current.trackingSourceUrl,
)
