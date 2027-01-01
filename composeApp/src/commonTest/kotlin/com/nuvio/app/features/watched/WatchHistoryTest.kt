package com.nuvio.app.features.watched

import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchHistoryTest {
    private val day = 24L * 60L * 60L * 1_000L
    private val base = 1_798_761_600_000L

    @Test
    fun episodesOfOneDayAreOneRowAndDaysAreNewestFirst() {
        val days = history(
            progress = listOf(
                play("tt1", episode = 1, at = base, positionMs = 1_000L),
                play("tt1", episode = 2, at = base + 1_000L, positionMs = 1_000L),
                play("tt1", episode = 3, at = base + day, positionMs = 400L),
                film("tt2", at = base + 2_000L, positionMs = 1_000L),
            ),
        )

        assertEquals(listOf("1", "0"), days.map { it.dateIso })
        assertEquals(40, days[0].entries.single().percentWatched)
        assertEquals(listOf("tt2", "tt1"), days[1].entries.map { it.contentId })
        val show = days[1].entries.last()
        assertEquals(listOf(1, 2), show.episodes.map { it.episode })
        assertNull(show.percentWatched)
        assertTrue(isEpisodeRun(show.episodes))
    }

    @Test
    fun aMarkAndThePositionOfTheSameEpisodeCountOnceOnTheLaterDay() {
        val days = history(
            progress = listOf(play("tt1", episode = 1, at = base + day, positionMs = 1_000L)),
            watched = listOf(mark("tt1", episode = 1, at = base)),
        )

        assertEquals(listOf("1"), days.map { it.dateIso })
    }

    @Test
    fun theMarkOfAWholeShowAndMarksWithoutATimeAreLeftOut() {
        val days = history(
            watched = listOf(
                mark("tt1", episode = null, at = base).copy(season = null),
                mark("tt1", episode = 1, at = 0L),
            ),
        )

        assertTrue(days.isEmpty())
    }

    @Test
    fun aShowIsNeverNamedAfterOneOfItsEpisodes() {
        val markedOnDetailsPage = mark("tt1", episode = 1, at = base).copy(name = "Pilot", videoId = "tt1:1:1", poster = "still")

        val unknown = history(watched = listOf(markedOnDetailsPage)).single().entries.single()
        assertNull(unknown.title)
        assertNull(unknown.poster)

        val known = history(
            watched = listOf(markedOnDetailsPage),
            library = listOf(LibraryItem(id = "tt1", type = "series", name = "Show", poster = "poster", savedAtEpochMs = 1L)),
        ).single().entries.single()
        assertEquals("Show", known.title)
        assertEquals("poster", known.poster)
    }

    @Test
    fun anIdIsNotATitle() {
        val entry = history(progress = listOf(film("tt2", at = base, positionMs = 1_000L).copy(title = "tt2")))
            .single().entries.single()
        assertNull(entry.title)
    }

    @Test
    fun onlyTheNewestTitlesAreListed() {
        val days = history(
            progress = (1..5).map { index -> film("tt$index", at = base + index, positionMs = 1_000L) },
            limit = 2,
        )
        assertEquals(listOf("tt5", "tt4"), days.single().entries.map { it.contentId })
    }

    @Test
    fun aRunHasNoGapAndStaysInOneSeason() {
        assertFalse(isEpisodeRun(listOf(WatchHistoryEpisode(1, 1), WatchHistoryEpisode(1, 3))))
        assertFalse(isEpisodeRun(listOf(WatchHistoryEpisode(1, 1), WatchHistoryEpisode(2, 2))))
        assertFalse(isEpisodeRun(listOf(WatchHistoryEpisode(1, 1))))
    }

    private fun history(
        progress: List<WatchProgressEntry> = emptyList(),
        watched: List<WatchedItem> = emptyList(),
        library: List<LibraryItem> = emptyList(),
        limit: Int = WatchHistoryEntryLimit,
    ) = buildWatchHistory(
        progressEntries = progress,
        watchedItems = watched,
        libraryItems = library,
        localDateOf = { epochMs -> ((epochMs - base) / day).toString() },
        limit = limit,
    )

    private fun play(contentId: String, episode: Int, at: Long, positionMs: Long) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = contentId,
        parentMetaType = "series",
        videoId = "$contentId:1:$episode",
        title = "Show",
        seasonNumber = 1,
        episodeNumber = episode,
        lastPositionMs = positionMs,
        durationMs = 1_000L,
        lastUpdatedEpochMs = at,
    )

    private fun film(contentId: String, at: Long, positionMs: Long) = WatchProgressEntry(
        contentType = "movie",
        parentMetaId = contentId,
        parentMetaType = "movie",
        videoId = contentId,
        title = "Film",
        lastPositionMs = positionMs,
        durationMs = 1_000L,
        lastUpdatedEpochMs = at,
    )

    private fun mark(contentId: String, episode: Int?, at: Long) = WatchedItem(
        id = contentId,
        type = "series",
        name = "Show",
        season = 1,
        episode = episode,
        markedAtEpochMs = at,
    )
}
