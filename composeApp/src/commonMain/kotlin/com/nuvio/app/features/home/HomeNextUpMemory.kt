package com.nuvio.app.features.home

import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** Everything that decides whether a series has a next episode to offer today. */
internal data class HomeNextUpInputs(
    val seedSeason: Int,
    val seedEpisode: Int,
    val todayIsoDate: String,
    val preferFurthestEpisode: Boolean,
    val showUnairedNextUp: Boolean,
    val dismissedNextUpKeys: Set<String>,
    val progress: Set<Pair<String, Boolean>>,
    val watchedEpisodes: Set<Pair<Int?, Int?>>,
    /** A tracker lists one title under several ids, so there any change of its history counts. */
    val sharedHistory: List<WatchProgressEntry>?,
)

internal fun homeNextUpInputs(
    candidates: List<CompletedSeriesCandidate>,
    progressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    todayIsoDate: String,
    preferFurthestEpisode: Boolean,
    showUnairedNextUp: Boolean,
    dismissedNextUpKeys: Set<String>,
    providerOwnsCompletedHistory: Boolean,
): Map<String, HomeNextUpInputs> {
    val progressBySeries = progressEntries.groupBy(WatchProgressEntry::parentMetaId)
    val watchedBySeries = watchedItems.groupBy(WatchedItem::id)
    return candidates.associate { candidate ->
        val contentId = candidate.content.id
        contentId to HomeNextUpInputs(
            seedSeason = candidate.seasonNumber,
            seedEpisode = candidate.episodeNumber,
            todayIsoDate = todayIsoDate,
            preferFurthestEpisode = preferFurthestEpisode,
            showUnairedNextUp = showUnairedNextUp,
            dismissedNextUpKeys = dismissedNextUpKeys,
            progress = progressBySeries[contentId].orEmpty()
                .mapTo(mutableSetOf()) { entry -> entry.videoId to entry.isEffectivelyCompleted },
            watchedEpisodes = watchedBySeries[contentId].orEmpty()
                .mapTo(mutableSetOf()) { item -> item.season to item.episode },
            sharedHistory = progressEntries.takeIf { providerOwnsCompletedHistory },
        )
    }
}

/**
 * The series that were found to have no next episode, with what that was based on. Home is composed again after every
 * title and every player, and would otherwise load each finished series of the history again on every return.
 */
internal class HomeNextUpMemory {
    private data class Key(val profileId: Int, val source: WatchProgressSource, val contentId: String)

    private val lock = SynchronizedObject()
    private val inputsWithoutNextUp = mutableMapOf<Key, HomeNextUpInputs>()

    fun withoutNextUp(
        profileId: Int,
        source: WatchProgressSource,
        inputsByContentId: Map<String, HomeNextUpInputs>,
    ): Set<String> = synchronized(lock) {
        inputsByContentId
            .filter { (contentId, inputs) -> inputsWithoutNextUp[Key(profileId, source, contentId)] == inputs }
            .keys
    }

    fun remember(profileId: Int, source: WatchProgressSource, contentId: String, inputs: HomeNextUpInputs) {
        synchronized(lock) { inputsWithoutNextUp[Key(profileId, source, contentId)] = inputs }
    }
}

internal val homeNextUpMemory = HomeNextUpMemory()
