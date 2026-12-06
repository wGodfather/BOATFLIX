package com.nuvio.app.features.calendar

import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.time.parseEpisodeReleaseEpochMs
import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.core.time.parseIsoCalendarDate
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.notifications.buildTrackedShowKey
import com.nuvio.app.features.notifications.isSeriesLibraryType
import com.nuvio.app.features.watchprogress.WatchProgressEntry

/** Upper bound of series looked up per calendar load; each one costs at most a few requests. */
internal const val CalendarSeriesLimit = 40
internal const val CalendarPastDays = 7
internal const val CalendarFutureDays = 30

/** A series the active profile follows: saved in the library and/or with watch progress. */
internal data class CalendarSeries(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val engagedAtEpochMs: Long = 0L,
) {
    val key: String
        get() = buildTrackedShowKey(type, id)
}

/** One dated episode. [releaseDateIso] is the viewer's local calendar date (yyyy-MM-dd). */
internal data class CalendarEpisode(
    val seriesId: String,
    val seriesType: String,
    val seriesName: String,
    val poster: String?,
    /** Identity of the show as the metadata source names it; the same show can be followed under two ids. */
    val contentKey: String,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val releaseDateIso: String,
    val releaseEpochMs: Long?,
)

internal enum class CalendarDayKind {
    TODAY,
    TOMORROW,
    OTHER,
}

internal data class CalendarEntry(
    val key: String,
    val episode: CalendarEpisode,
    val isReleased: Boolean,
)

internal data class CalendarDay(
    val dateIso: String,
    val kind: CalendarDayKind,
    val entries: List<CalendarEntry>,
)

/**
 * Library series plus series with watch progress, one entry per show, most recently engaged first
 * (saved or last watched, whichever is later), capped at [limit]. Library data wins when a show is
 * in both. Progress of shows hidden from progress (dropped) does not count as following.
 */
internal fun selectCalendarSeries(
    libraryItems: List<LibraryItem>,
    progressEntries: List<WatchProgressEntry>,
    hiddenProgressContentIds: Set<String> = emptySet(),
    limit: Int = CalendarSeriesLimit,
): List<CalendarSeries> {
    val byKey = linkedMapOf<String, CalendarSeries>()

    fun merge(candidate: CalendarSeries) {
        if (candidate.id.isBlank()) return
        val key = candidate.key
        val existing = byKey[key]
        byKey[key] = if (existing == null) {
            candidate
        } else {
            existing.copy(
                name = existing.name.ifBlank { candidate.name },
                poster = existing.poster?.takeIf(String::isNotBlank) ?: candidate.poster,
                engagedAtEpochMs = maxOf(existing.engagedAtEpochMs, candidate.engagedAtEpochMs),
            )
        }
    }

    libraryItems.forEach { item ->
        if (!isSeriesLibraryType(item.type)) return@forEach
        merge(
            CalendarSeries(
                id = item.id.trim(),
                type = item.type,
                name = item.name,
                poster = item.poster,
                engagedAtEpochMs = item.savedAtEpochMs,
            ),
        )
    }
    progressEntries.forEach { entry ->
        if (!isSeriesLibraryType(entry.parentMetaType)) return@forEach
        if (entry.parentMetaId in hiddenProgressContentIds) return@forEach
        merge(
            CalendarSeries(
                id = entry.parentMetaId.trim(),
                type = entry.parentMetaType,
                name = entry.title,
                poster = entry.poster,
                engagedAtEpochMs = entry.lastUpdatedEpochMs,
            ),
        )
    }

    return byKey.values
        .sortedWith(
            compareByDescending<CalendarSeries> { it.engagedAtEpochMs }
                .thenBy { it.name.lowercase() }
                .thenBy { it.key },
        )
        .take(limit.coerceAtLeast(0))
}

/**
 * The dated episodes of [meta] for [series]. Videos without a season/episode number or without a
 * parseable release date are skipped, as are those released before [minEpochDay].
 */
internal fun extractCalendarEpisodes(
    series: CalendarSeries,
    meta: MetaDetails,
    minEpochDay: Long = Long.MIN_VALUE,
    localDateOf: (String?) -> String? = { raw -> parseEpisodeReleaseLocalDate(raw) },
    epochMsOf: (String?) -> Long? = { raw -> parseEpisodeReleaseEpochMs(raw) },
): List<CalendarEpisode> {
    val contentKey = buildTrackedShowKey(series.type, meta.id.ifBlank { series.id })
    val seriesName = series.name.ifBlank { meta.name }.ifBlank { series.id }
    val poster = series.poster?.takeIf(String::isNotBlank) ?: meta.poster?.takeIf(String::isNotBlank)

    return meta.videos.mapNotNull { video ->
        if (video.season == null && video.episode == null) return@mapNotNull null
        val releaseDate = parseIsoCalendarDate(localDateOf(video.released)) ?: return@mapNotNull null
        if (isoEpochDay(releaseDate) < minEpochDay) return@mapNotNull null

        CalendarEpisode(
            seriesId = series.id,
            seriesType = series.type,
            seriesName = seriesName,
            poster = poster,
            contentKey = contentKey,
            videoId = video.id,
            season = video.season,
            episode = video.episode,
            episodeTitle = video.title.trim().takeIf(String::isNotEmpty),
            releaseDateIso = releaseDate,
            releaseEpochMs = epochMsOf(video.released),
        )
    }
}

internal fun calendarDayKind(dateIso: String, todayIsoDate: String): CalendarDayKind {
    val date = parseIsoCalendarDate(dateIso) ?: return CalendarDayKind.OTHER
    val today = parseIsoCalendarDate(todayIsoDate) ?: return CalendarDayKind.OTHER
    return when (isoEpochDay(date) - isoEpochDay(today)) {
        0L -> CalendarDayKind.TODAY
        1L -> CalendarDayKind.TOMORROW
        else -> CalendarDayKind.OTHER
    }
}

/**
 * Groups the episodes released in the last [pastDays] days or releasing in the next [futureDays]
 * days by local date. Today and the coming days come first in date order, then the past days,
 * newest first. An episode dated today counts as released once its release instant has passed.
 */
internal fun buildCalendarDays(
    episodes: List<CalendarEpisode>,
    todayIsoDate: String,
    nowEpochMs: Long,
    pastDays: Int = CalendarPastDays,
    futureDays: Int = CalendarFutureDays,
): List<CalendarDay> {
    val today = parseIsoCalendarDate(todayIsoDate) ?: return emptyList()
    val todayEpochDay = isoEpochDay(today)

    val entriesByOffset = episodes
        .mapNotNull { episode ->
            val date = parseIsoCalendarDate(episode.releaseDateIso) ?: return@mapNotNull null
            val offset = isoEpochDay(date) - todayEpochDay
            if (offset < -pastDays.toLong() || offset > futureDays.toLong()) return@mapNotNull null
            offset to CalendarEntry(
                key = calendarEntryKey(episode),
                episode = episode,
                isReleased = when {
                    offset < 0L -> true
                    offset > 0L -> false
                    else -> episode.releaseEpochMs?.let { it <= nowEpochMs } ?: true
                },
            )
        }
        .distinctBy { (_, entry) -> entry.key }
        .groupBy(keySelector = { it.first }, valueTransform = { it.second })

    val (upcomingOffsets, pastOffsets) = entriesByOffset.keys.partition { it >= 0L }
    return (upcomingOffsets.sorted() + pastOffsets.sortedDescending()).map { offset ->
        val entries = entriesByOffset.getValue(offset).sortedWith(CalendarEntryComparator)
        val dateIso = entries.first().episode.releaseDateIso
        CalendarDay(
            dateIso = dateIso,
            kind = calendarDayKind(dateIso, today),
            entries = entries,
        )
    }
}

private fun calendarEntryKey(episode: CalendarEpisode): String =
    if (episode.season != null && episode.episode != null) {
        "${episode.contentKey}|${episode.season}|${episode.episode}"
    } else {
        "${episode.contentKey}|${episode.videoId}"
    }

private val CalendarEntryComparator = compareBy<CalendarEntry>(
    { it.episode.releaseEpochMs ?: Long.MAX_VALUE },
    { it.episode.seriesName.lowercase() },
    { it.episode.season ?: Int.MAX_VALUE },
    { it.episode.episode ?: Int.MAX_VALUE },
)
