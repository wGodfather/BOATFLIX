package com.nuvio.app.features.watchprogress

internal class WatchProgressBackupChange(
    val entry: WatchProgressEntry,
    val previous: WatchProgressEntry?,
    val newlyDirty: Boolean,
    val pendingDeleteAtEpochMs: Long?,
)

private typealias ProgressIdentity = Triple<String, Int?, Int?>

private fun WatchProgressEntry.logicalIdentity(): ProgressIdentity =
    Triple(parentMetaId, seasonNumber, episodeNumber)

/**
 * The rows a backup adds to or replaces in the local progress. Rows are matched by title, season and
 * episode, because the progress key can be a server key that means nothing on another device; a matched row
 * keeps the key it has here. Only a row updated later replaces an existing one, so restoring the same
 * backup again changes nothing.
 */
internal fun watchProgressBackupChanges(
    local: Collection<WatchProgressEntry>,
    imported: Collection<WatchProgressEntry>,
): List<WatchProgressEntry> {
    val localByIdentity = local.groupBy { entry -> entry.logicalIdentity() }
    val localKeys = local.mapTo(mutableSetOf()) { entry -> entry.resolvedProgressKey() }
    return imported
        .map { entry -> entry.copy(progressKey = null).normalizedCompletion() }
        .newestByProgressKey()
        .values
        .mapNotNull { entry ->
            val matches = localByIdentity[entry.logicalIdentity()].orEmpty()
            val current = matches.maxWithOrNull(watchProgressEntryFreshnessComparator)
            when {
                // Another title's row can already use this key; it must not be overwritten.
                current == null -> entry.takeIf { it.resolvedProgressKey() !in localKeys }
                entry.lastUpdatedEpochMs <= current.lastUpdatedEpochMs -> null
                else -> matches.resolveIdentityForUpsert(entry).withMissingDetailsFrom(current)
            }
        }
}

/** A backup leaves out links that may hold a personal key; the local copy may still have them. */
private fun WatchProgressEntry.withMissingDetailsFrom(current: WatchProgressEntry): WatchProgressEntry = copy(
    logo = logo ?: current.logo,
    poster = poster ?: current.poster,
    background = background ?: current.background,
    episodeTitle = episodeTitle ?: current.episodeTitle,
    episodeThumbnail = episodeThumbnail ?: current.episodeThumbnail,
    pauseDescription = pauseDescription ?: current.pauseDescription,
    providerName = providerName ?: current.providerName,
    providerAddonId = providerAddonId ?: current.providerAddonId,
)
