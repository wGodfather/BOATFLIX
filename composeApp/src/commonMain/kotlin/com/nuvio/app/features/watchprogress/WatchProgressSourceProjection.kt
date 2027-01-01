package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.WatchProgressSource

/**
 * With a remote provider (Trakt, Simkl, ...) as the source, the provider list is the base, but the
 * positions this device stored locally are kept:
 * - A local row whose title the provider lists under another id (tmdb:... locally, imdb at Trakt) is
 *   shown under the provider's id, so one title never appears twice. Its stored progress key is kept.
 * - A local row replaces the provider rows for the same item (same video id, or same title + season +
 *   episode) when it is at least as new; a provider row only wins when it is newer.
 * - A local row the provider does not know (played offline, the scrobble failed, the app died before
 *   the pause scrobble, or the provider is not loaded yet after a restart) is added while it is still
 *   in progress. A finished local row is only used to replace an older provider row: the provider owns
 *   the watched history, so finished rows it does not know (e.g. history from before it was connected)
 *   stay hidden and cannot create next-up cards.
 *
 * [contentIdAliases] returns the ids the provider knows for a title (imdb, tmdb:, trakt:).
 */
internal fun projectWatchProgressSourceEntries(
    source: WatchProgressSource,
    nuvioEntries: Collection<WatchProgressEntry>,
    providerEntries: Collection<WatchProgressEntry>,
    contentIdAliases: (contentId: String, isSeries: Boolean) -> Set<String> = { _, _ -> emptySet() },
): List<WatchProgressEntry> {
    if (source.providerId == null) return nuvioEntries.toList()
    if (nuvioEntries.isEmpty()) return providerEntries.toList()

    val providerContentIds = providerEntries.mapTo(HashSet()) { entry -> entry.parentMetaId to entry.isSeriesItem() }
    val projected: MutableList<WatchProgressEntry?> = providerEntries.toMutableList()
    val indicesByVideoId = HashMap<String, MutableList<Int>>()
    val indicesByItem = HashMap<Triple<String, Int?, Int?>, MutableList<Int>>()
    fun index(position: Int, entry: WatchProgressEntry) {
        indicesByVideoId.getOrPut(entry.videoId) { mutableListOf() } += position
        indicesByItem.getOrPut(entry.itemKey()) { mutableListOf() } += position
    }
    projected.forEachIndexed { position, entry -> index(position, requireNotNull(entry)) }

    nuvioEntries.forEach { stored ->
        val local = stored.alignedWithProviderIds(providerContentIds, contentIdAliases)
        val matches = (indicesByVideoId[local.videoId].orEmpty() + indicesByItem[local.itemKey()].orEmpty())
            .distinct()
            .filter { position -> projected[position] != null }
        if (matches.isEmpty() && local.isEffectivelyCompleted) return@forEach
        val newestMatchUpdate = matches.maxOfOrNull { position ->
            requireNotNull(projected[position]).lastUpdatedEpochMs
        }
        if (newestMatchUpdate == null || local.lastUpdatedEpochMs >= newestMatchUpdate) {
            matches.forEach { position -> projected[position] = null }
            projected += local
            index(projected.lastIndex, local)
        }
    }
    return projected.filterNotNull()
}

private fun WatchProgressEntry.alignedWithProviderIds(
    providerContentIds: Set<Pair<String, Boolean>>,
    contentIdAliases: (contentId: String, isSeries: Boolean) -> Set<String>,
): WatchProgressEntry {
    val isSeries = isSeriesItem()
    if ((parentMetaId to isSeries) in providerContentIds) return this
    val providerId = contentIdAliases(parentMetaId, isSeries)
        .filter { alias -> alias != parentMetaId && (alias to isSeries) in providerContentIds }
        .minOrNull()
        ?: return this
    // Keep the stored progress key: removal and sync still address the stored row.
    val keyed = withResolvedProgressKey()
    val alignedVideoId = when (keyed.videoId) {
        keyed.parentMetaId -> providerId
        buildPlaybackVideoId(keyed.parentMetaId, keyed.seasonNumber, keyed.episodeNumber) ->
            buildPlaybackVideoId(providerId, keyed.seasonNumber, keyed.episodeNumber)
        else -> keyed.videoId
    }
    return keyed.copy(parentMetaId = providerId, videoId = alignedVideoId)
}

internal fun WatchProgressEntry.isSeriesItem(): Boolean =
    (seasonNumber != null && episodeNumber != null) || parentMetaType.isSeriesTypeForContinueWatching()

private fun WatchProgressEntry.itemKey(): Triple<String, Int?, Int?> =
    Triple(parentMetaId, seasonNumber, episodeNumber)
