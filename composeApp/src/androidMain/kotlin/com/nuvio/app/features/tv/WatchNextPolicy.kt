package com.nuvio.app.features.tv

import com.nuvio.app.features.watchprogress.WatchProgressEntry

/** Values published for one title in the TV "Watch Next" row. Title, art and progress only. */
internal data class WatchNextProgram(
    /** Stable per title (a series keeps one row across episodes). */
    val providerId: String,
    val isEpisode: Boolean,
    val title: String,
    val episodeTitle: String?,
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    val positionMs: Long,
    val durationMs: Long,
    val lastEngagementMs: Long,
    val posterUri: String?,
    /** Deep-link target: "movie" or "series". */
    val deepLinkType: String,
    val deepLinkId: String,
)

internal data class WatchNextPlan(
    val inserts: List<WatchNextProgram>,
    /** Row id to new values. */
    val updates: List<Pair<Long, WatchNextProgram>>,
    /** Provider id to row id. */
    val deletes: List<Pair<String, Long>>,
) {
    val isEmpty: Boolean get() = inserts.isEmpty() && updates.isEmpty() && deletes.isEmpty()
}

internal object WatchNextPolicy {
    const val MAX_ITEMS = 10

    /** Newest titles first, one per provider id, capped at [MAX_ITEMS]. */
    fun select(entries: List<WatchProgressEntry>): List<WatchNextProgram> =
        entries
            .sortedByDescending(WatchProgressEntry::lastUpdatedEpochMs)
            .mapNotNull(::programFor)
            .distinctBy(WatchNextProgram::providerId)
            .take(MAX_ITEMS)

    /** The stable row key of a title, also for an entry that cannot be shown yet. */
    fun providerIdFor(entry: WatchProgressEntry): String? {
        val id = entry.parentMetaId.trim()
        if (id.isEmpty()) return null
        val type = deepLinkType(entry.parentMetaType) ?: return null
        return "$type:$id"
    }

    fun programFor(entry: WatchProgressEntry): WatchNextProgram? {
        val providerId = providerIdFor(entry) ?: return null
        val id = entry.parentMetaId.trim()
        val title = entry.title.trim()
        // An unresolved title falls back to the raw id; nothing useful to show then.
        if (title.isEmpty() || title == id) return null
        val type = providerId.substringBefore(':')
        val isEpisode = entry.isEpisode
        return WatchNextProgram(
            providerId = providerId,
            isEpisode = isEpisode,
            title = title,
            episodeTitle = if (isEpisode) entry.episodeTitle?.trim()?.takeIf(String::isNotEmpty) else null,
            seasonNumber = if (isEpisode) entry.seasonNumber else null,
            episodeNumber = if (isEpisode) entry.episodeNumber else null,
            positionMs = entry.lastPositionMs.coerceAtLeast(0L),
            durationMs = entry.durationMs.coerceAtLeast(0L),
            lastEngagementMs = entry.lastUpdatedEpochMs,
            posterUri = entry.poster?.trim()?.takeIf(::isHttpUrl),
            deepLinkType = type,
            deepLinkId = id,
        )
    }

    /**
     * [published] maps provider id to row id of rows that exist. [lastSent] holds the values last
     * written (or attempted) per provider id; an unchanged title is not written again, and a title
     * whose row vanished (e.g. removed by the user) is only re-inserted once its values change.
     * [keepIds] are titles still in progress that cannot be shown right now (title not loaded yet):
     * their rows stay as they are.
     */
    fun plan(
        current: List<WatchNextProgram>,
        published: Map<String, Long>,
        lastSent: Map<String, WatchNextProgram>,
        keepIds: Set<String> = emptySet(),
    ): WatchNextPlan {
        val inserts = mutableListOf<WatchNextProgram>()
        val updates = mutableListOf<Pair<Long, WatchNextProgram>>()
        current.forEach { program ->
            if (lastSent[program.providerId] == program) return@forEach
            val rowId = published[program.providerId]
            if (rowId != null) updates += rowId to program else inserts += program
        }
        val currentIds = current.mapTo(HashSet(), WatchNextProgram::providerId)
        val deletes = published.filterKeys { it !in currentIds && it !in keepIds }.map { (id, row) -> id to row }
        return WatchNextPlan(inserts = inserts, updates = updates, deletes = deletes)
    }

    private fun deepLinkType(parentMetaType: String): String? =
        when (parentMetaType.trim().lowercase()) {
            "movie", "movies", "film", "films" -> "movie"
            "series", "show", "shows", "tv", "tvshow", "tvshows" -> "series"
            else -> null
        }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)
}
