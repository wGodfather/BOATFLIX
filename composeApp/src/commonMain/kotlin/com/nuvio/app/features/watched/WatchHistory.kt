package com.nuvio.app.features.watched

import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watching.domain.isSeriesLikeWatchingContentType
import com.nuvio.app.features.watchprogress.WatchProgressEntry

internal const val WatchHistoryEntryLimit = 300
private const val MinPlausibleWatchedAtEpochMs = 946_684_800_000L

internal data class WatchHistoryEpisode(
    val season: Int?,
    val episode: Int,
)

/** A title watched on one day: a film, or the episodes of a show. */
internal data class WatchHistoryEntry(
    val contentId: String,
    val contentType: String,
    /** Null when this device only knows the id, or only episode titles, of the show. */
    val title: String?,
    val poster: String?,
    val episodes: List<WatchHistoryEpisode>,
    /** Set when nothing of this entry was watched to the end. */
    val percentWatched: Int?,
    val watchedAtEpochMs: Long,
)

internal data class WatchHistoryDay(
    val dateIso: String,
    val entries: List<WatchHistoryEntry>,
)

private data class WatchHistoryPlay(
    val contentId: String,
    val contentType: String,
    val season: Int?,
    val episode: Int?,
    val watchedAtEpochMs: Long,
    val percentWatched: Int?,
)

/**
 * The newest [limit] titles from the saved positions and the watched marks, grouped by the viewer's
 * calendar day. Each film or episode appears once, on the day it was last watched or marked.
 */
internal fun buildWatchHistory(
    progressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    libraryItems: List<LibraryItem>,
    localDateOf: (Long) -> String?,
    limit: Int = WatchHistoryEntryLimit,
): List<WatchHistoryDay> {
    val plays = HashMap<Triple<String, Int?, Int?>, WatchHistoryPlay>()
    fun add(play: WatchHistoryPlay) {
        if (play.contentId.isBlank() || play.watchedAtEpochMs < MinPlausibleWatchedAtEpochMs) return
        val key = Triple(play.contentId, play.season, play.episode)
        val existing = plays[key]
        val isNewer = existing == null ||
            play.watchedAtEpochMs > existing.watchedAtEpochMs ||
            (play.watchedAtEpochMs == existing.watchedAtEpochMs && play.percentWatched == null)
        if (isNewer) plays[key] = play
    }

    progressEntries.forEach { entry ->
        if (entry.contentType == CloudLibraryContentType || entry.parentMetaType == CloudLibraryContentType) return@forEach
        add(
            WatchHistoryPlay(
                contentId = entry.parentMetaId,
                contentType = entry.parentMetaType,
                season = entry.seasonNumber,
                episode = entry.episodeNumber,
                watchedAtEpochMs = entry.lastUpdatedEpochMs,
                percentWatched = if (entry.isEffectivelyCompleted) {
                    null
                } else {
                    (entry.progressFraction * 100f).toInt().coerceIn(1, 99)
                },
            ),
        )
    }
    watchedItems.forEach { item ->
        // The mark of a whole show only sums up its episodes.
        if (item.episode == null && item.type.isSeriesLikeWatchingContentType(includeAnime = true)) return@forEach
        add(
            WatchHistoryPlay(
                contentId = item.id,
                contentType = item.type,
                season = item.season,
                episode = item.episode,
                watchedAtEpochMs = normalizeWatchedMarkedAtEpochMs(item.markedAtEpochMs),
                percentWatched = null,
            ),
        )
    }

    val titles = watchHistoryTitles(progressEntries, watchedItems, libraryItems)
    return plays.values
        .mapNotNull { play -> localDateOf(play.watchedAtEpochMs)?.let { dateIso -> dateIso to play } }
        .groupBy { (dateIso, play) -> dateIso to play.contentId }
        .map { (dayAndContent, datedPlays) ->
            val dayPlays = datedPlays.map { (_, play) -> play }
            val newest = dayPlays.maxBy { play -> play.watchedAtEpochMs }
            val title = titles[newest.contentId]
            dayAndContent.first to WatchHistoryEntry(
                contentId = newest.contentId,
                contentType = newest.contentType,
                title = title?.name,
                poster = title?.poster,
                episodes = dayPlays
                    .mapNotNull { play -> play.episode?.let { episode -> WatchHistoryEpisode(play.season, episode) } }
                    .sortedWith(compareBy<WatchHistoryEpisode>({ it.season ?: 0 }, { it.episode })),
                percentWatched = newest.percentWatched.takeIf { dayPlays.all { play -> play.percentWatched != null } },
                watchedAtEpochMs = newest.watchedAtEpochMs,
            )
        }
        .sortedWith(
            compareByDescending<Pair<String, WatchHistoryEntry>> { (_, entry) -> entry.watchedAtEpochMs }
                .thenBy { (_, entry) -> entry.contentId },
        )
        .take(limit)
        .groupBy({ (dateIso, _) -> dateIso }, { (_, entry) -> entry })
        .map { (dateIso, entries) -> WatchHistoryDay(dateIso = dateIso, entries = entries) }
}

private class WatchHistoryTitle(val name: String?, val poster: String?)

private fun watchHistoryTitles(
    progressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    libraryItems: List<LibraryItem>,
): Map<String, WatchHistoryTitle> {
    val titles = HashMap<String, WatchHistoryTitle>()
    // Rows without metadata carry their id as the title.
    fun add(contentId: String, name: String, poster: String?) {
        val existing = titles[contentId]
        titles[contentId] = WatchHistoryTitle(
            name = existing?.name ?: name.takeIf { it.isNotBlank() && it != contentId },
            poster = existing?.poster ?: poster?.takeIf(String::isNotBlank),
        )
    }
    libraryItems.forEach { item -> add(item.id, item.name, item.poster) }
    progressEntries.forEach { entry -> add(entry.parentMetaId, entry.title, entry.poster) }
    watchedItems.forEach { item ->
        // A mark made on the details page names the episode and shows its still; it has a video id.
        if (item.episode == null || item.videoId == null) add(item.id, item.name, item.poster)
    }
    return titles
}

/** Whether [episodes] follow each other without a gap in one season. */
internal fun isEpisodeRun(episodes: List<WatchHistoryEpisode>): Boolean =
    episodes.size > 1 && episodes.zipWithNext().all { (first, second) ->
        first.season == second.season && second.episode == first.episode + 1
    }
