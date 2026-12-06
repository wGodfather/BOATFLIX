package com.nuvio.app.features.calendar

import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalendarModelsTest {

    @Test
    fun `series set merges library and watch progress and ignores other content`() {
        val selected = selectCalendarSeries(
            libraryItems = listOf(
                libraryItem(id = "tt1", name = "Saved Only", savedAt = 100L),
                libraryItem(id = "tt2", name = "Saved And Watched", savedAt = 50L, poster = "library-poster"),
                libraryItem(id = "tt9", name = "A Movie", savedAt = 900L, type = "movie"),
            ),
            progressEntries = listOf(
                progressEntry(id = "tt2", title = "Other Title", updatedAt = 300L, type = "tv", poster = "progress-poster"),
                progressEntry(id = "tt2", title = "Other Title", updatedAt = 200L),
                progressEntry(id = "tt3", title = "Watched Only", updatedAt = 250L, poster = "progress-poster"),
                progressEntry(id = "tt8", title = "Watched Movie", updatedAt = 999L, type = "movie"),
                progressEntry(id = "cloud-1", title = "Cloud File", updatedAt = 999L, type = "cloud"),
            ),
        )

        assertEquals(listOf("tt2", "tt3", "tt1"), selected.map { it.id })
        val merged = selected.first()
        assertEquals("Saved And Watched", merged.name)
        assertEquals("series", merged.type)
        assertEquals("library-poster", merged.poster)
        assertEquals(300L, merged.engagedAtEpochMs)
        assertEquals("progress-poster", selected[1].poster)
    }

    @Test
    fun `series set keeps the most recently engaged up to the limit`() {
        val library = (1..30).map { index -> libraryItem(id = "lib$index", name = "Lib $index", savedAt = index.toLong()) }
        val progress = (1..30).map { index ->
            progressEntry(id = "prog$index", title = "Prog $index", updatedAt = 1_000L + index)
        }

        val selected = selectCalendarSeries(libraryItems = library, progressEntries = progress)

        assertEquals(CalendarSeriesLimit, selected.size)
        assertEquals("prog30", selected.first().id)
        assertEquals((30 downTo 1).map { "prog$it" } + (30 downTo 21).map { "lib$it" }, selected.map { it.id })
        assertEquals(
            listOf("prog30", "prog29"),
            selectCalendarSeries(libraryItems = library, progressEntries = progress, limit = 2).map { it.id },
        )
    }

    @Test
    fun `progress of hidden shows does not count unless the show is in the library`() {
        val selected = selectCalendarSeries(
            libraryItems = listOf(libraryItem(id = "tt1", name = "Saved", savedAt = 10L)),
            progressEntries = listOf(
                progressEntry(id = "tt1", title = "Saved", updatedAt = 500L),
                progressEntry(id = "tt2", title = "Dropped", updatedAt = 600L),
            ),
            hiddenProgressContentIds = setOf("tt1", "tt2"),
        )

        assertEquals(listOf("tt1"), selected.map { it.id })
        assertEquals(10L, selected.single().engagedAtEpochMs)
    }

    @Test
    fun `episodes need a number and a parseable release date`() {
        val series = CalendarSeries(id = "tt1", type = "series", name = "", poster = null)
        val meta = MetaDetails(
            id = "tt1",
            type = "series",
            name = "Meta Name",
            poster = "meta-poster",
            videos = listOf(
                MetaVideo(id = "tt1:1:1", title = " Pilot ", released = "2026-12-01", season = 1, episode = 1),
                MetaVideo(id = "tt1:1:2", title = "", released = "2026-12-08T02:00:00.000Z", season = 1, episode = 2),
                MetaVideo(id = "tt1:1:3", title = "No Date", released = null, season = 1, episode = 3),
                MetaVideo(id = "tt1:1:4", title = "Bad Date", released = "soon", season = 1, episode = 4),
                MetaVideo(id = "trailer", title = "Trailer", released = "2026-12-01"),
                MetaVideo(id = "tt1:1:0", title = "Old", released = "2026-11-01", season = 1, episode = 0),
            ),
        )

        val episodes = extractCalendarEpisodes(
            series = series,
            meta = meta,
            minEpochDay = epochDay("2026-11-28"),
            // Stand in for a viewer west of UTC: the timestamped release falls on the previous local day.
            localDateOf = { raw -> if (raw != null && raw.contains('T')) "2026-12-07" else raw },
        )

        assertEquals(listOf("tt1:1:1", "tt1:1:2"), episodes.map { it.videoId })
        val pilot = episodes.first()
        assertEquals("Meta Name", pilot.seriesName)
        assertEquals("meta-poster", pilot.poster)
        assertEquals("Pilot", pilot.episodeTitle)
        assertEquals("2026-12-01", pilot.releaseDateIso)
        assertEquals(epochDay("2026-12-01") * DayMs, pilot.releaseEpochMs)
        val second = episodes.last()
        assertNull(second.episodeTitle)
        assertEquals("2026-12-07", second.releaseDateIso)
        assertEquals(epochDay("2026-12-08") * DayMs + 2 * HourMs, second.releaseEpochMs)
    }

    @Test
    fun `window covers the last seven and the next thirty days inclusive`() {
        val days = buildCalendarDays(
            episodes = listOf(
                episode(number = 1, date = "2026-12-20"),
                episode(number = 2, date = "2026-12-21"),
                episode(number = 3, date = "2027-01-27"),
                episode(number = 4, date = "2027-01-28"),
                episode(number = 5, date = "2025-12-28"),
            ),
            todayIsoDate = "2026-12-28",
            nowEpochMs = 0L,
        )

        assertEquals(listOf("2027-01-27", "2026-12-21"), days.map { it.dateIso })
    }

    @Test
    fun `days start at today then the future then the past newest first`() {
        val days = buildCalendarDays(
            episodes = listOf(
                episode(number = 1, date = "2026-12-04"),
                episode(number = 2, date = "2026-12-05"),
                episode(number = 3, date = "2026-12-06"),
                episode(number = 4, date = "2026-12-07"),
                episode(number = 5, date = "2026-12-20"),
                episode(number = 6, date = "2027-01-02"),
            ),
            todayIsoDate = "2026-12-06",
            nowEpochMs = 0L,
        )

        assertEquals(
            listOf("2026-12-06", "2026-12-07", "2026-12-20", "2027-01-02", "2026-12-05", "2026-12-04"),
            days.map { it.dateIso },
        )
        assertEquals(
            listOf(
                CalendarDayKind.TODAY,
                CalendarDayKind.TOMORROW,
                CalendarDayKind.OTHER,
                CalendarDayKind.OTHER,
                CalendarDayKind.OTHER,
                CalendarDayKind.OTHER,
            ),
            days.map { it.kind },
        )
        assertEquals(
            listOf(false, false, false, true, true),
            days.drop(1).map { it.entries.single().isReleased },
        )
    }

    @Test
    fun `an episode dated today is released once its instant has passed`() {
        val now = epochDay("2026-12-06") * DayMs + 12 * HourMs
        val entries = buildCalendarDays(
            episodes = listOf(
                episode(number = 1, date = "2026-12-06", epochMs = now + 1L, name = "Later"),
                episode(number = 2, date = "2026-12-06", epochMs = now, name = "Now"),
                episode(number = 3, date = "2026-12-06", epochMs = null, name = "Undated Instant"),
            ),
            todayIsoDate = "2026-12-06",
            nowEpochMs = now,
        ).single().entries

        assertEquals(listOf("Now", "Later", "Undated Instant"), entries.map { it.episode.seriesName })
        assertEquals(listOf(true, false, true), entries.map { it.isReleased })
    }

    @Test
    fun `a day lists episodes by time then series and drops repeats of the same episode`() {
        val entries = buildCalendarDays(
            episodes = listOf(
                episode(number = 2, date = "2026-12-07", name = "beta", contentKey = "series:b"),
                episode(number = 2, date = "2026-12-07", name = "Alpha", contentKey = "series:a"),
                episode(number = 1, date = "2026-12-07", name = "Alpha", contentKey = "series:a"),
                // The same show followed under a second id resolves to the same content key.
                episode(number = 1, date = "2026-12-07", name = "Alpha Again", contentKey = "series:a"),
            ),
            todayIsoDate = "2026-12-06",
            nowEpochMs = 0L,
        ).single().entries

        assertEquals(
            listOf("Alpha" to 1, "Alpha" to 2, "beta" to 2),
            entries.map { it.episode.seriesName to it.episode.episode },
        )
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
    }

    @Test
    fun `day kind follows the given clock`() {
        assertEquals(CalendarDayKind.TODAY, calendarDayKind("2027-01-01", "2027-01-01"))
        assertEquals(CalendarDayKind.TOMORROW, calendarDayKind("2027-01-01", "2026-12-31"))
        assertEquals(CalendarDayKind.TOMORROW, calendarDayKind("2028-03-01", "2028-02-29"))
        assertEquals(CalendarDayKind.OTHER, calendarDayKind("2026-12-30", "2026-12-31"))
        assertEquals(CalendarDayKind.OTHER, calendarDayKind("2027-01-02", "2026-12-31"))
        assertEquals(CalendarDayKind.OTHER, calendarDayKind("not-a-date", "2026-12-31"))
    }

    @Test
    fun `an unreadable clock yields no days`() {
        val days = buildCalendarDays(
            episodes = listOf(episode(number = 1, date = "2026-12-06")),
            todayIsoDate = "",
            nowEpochMs = 0L,
        )

        assertTrue(days.isEmpty())
        assertFalse(
            buildCalendarDays(
                episodes = listOf(episode(number = 1, date = "2026-12-06")),
                todayIsoDate = "2026-12-06",
                nowEpochMs = 0L,
            ).isEmpty(),
        )
    }

    private fun libraryItem(
        id: String,
        name: String,
        savedAt: Long,
        type: String = "series",
        poster: String? = null,
    ) = LibraryItem(id = id, type = type, name = name, poster = poster, savedAtEpochMs = savedAt)

    private fun progressEntry(
        id: String,
        title: String,
        updatedAt: Long,
        type: String = "series",
        poster: String? = null,
    ) = WatchProgressEntry(
        contentType = type,
        parentMetaId = id,
        parentMetaType = type,
        videoId = "$id:1:1",
        title = title,
        poster = poster,
        seasonNumber = 1,
        episodeNumber = 1,
        lastPositionMs = 0L,
        durationMs = 0L,
        lastUpdatedEpochMs = updatedAt,
    )

    private fun episode(
        number: Int,
        date: String,
        epochMs: Long? = epochDay(date) * DayMs,
        name: String = "Show",
        contentKey: String = "series:tt1",
    ) = CalendarEpisode(
        seriesId = "tt1",
        seriesType = "series",
        seriesName = name,
        poster = null,
        contentKey = contentKey,
        videoId = "$contentKey:1:$number",
        season = 1,
        episode = number,
        episodeTitle = null,
        releaseDateIso = date,
        releaseEpochMs = epochMs,
    )

    private fun epochDay(date: String): Long = isoEpochDay(date)

    private companion object {
        const val HourMs = 60L * 60L * 1_000L
        const val DayMs = 24L * HourMs
    }
}
