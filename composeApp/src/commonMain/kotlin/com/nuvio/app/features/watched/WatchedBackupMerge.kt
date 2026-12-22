package com.nuvio.app.features.watched

internal class WatchedBackupApplication(
    val applied: Map<String, WatchedItem>,
    val previous: Map<String, WatchedItem>,
    val newlyDirtyKeys: Set<String>,
)

/**
 * The marks a backup adds to or replaces in the local history, by [watchedItemKey]. The same movie or
 * episode stored under a type alias (series/tv/anime) counts as the same mark, and an existing mark is
 * replaced only by a later one, so restoring the same backup again changes nothing.
 */
internal fun watchedBackupChanges(
    localByKey: Map<String, WatchedItem>,
    imported: Collection<WatchedItem>,
): Map<String, WatchedItem> {
    val changes = linkedMapOf<String, WatchedItem>()
    imported.map(WatchedItem::normalizedMarkedAt).forEach { item ->
        val ownKey = watchedItemKey(item.type, item.id, item.season, item.episode)
        val key = (listOf(ownKey) + watchedItemKeys(item.type, item.id, item.season, item.episode))
            .firstOrNull { candidate -> candidate in changes || candidate in localByKey }
            ?: ownKey
        val current = changes[key] ?: localByKey[key]
        when {
            current == null -> changes[key] = item
            item.markedAtEpochMs > normalizeWatchedMarkedAtEpochMs(current.markedAtEpochMs) ->
                changes[key] = item.copy(
                    id = current.id,
                    type = current.type,
                    name = item.name.ifBlank { current.name },
                    poster = item.poster ?: current.poster,
                    releaseInfo = item.releaseInfo ?: current.releaseInfo,
                    videoId = item.videoId ?: current.videoId,
                )
        }
    }
    return changes
}
