package com.nuvio.app.features.watched

import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatchedBadgeResolutionMemoTest {
    private val scope = WatchedBadgeScope(profileId = 1, source = WatchProgressSource.NUVIO_SYNC)
    private val memo = WatchedBadgeResolutionMemo(failureRetryMs = 1_000L)

    @Test
    fun onlyTheSeriesWithNewMarksIsLoadedAgain() {
        val first = mapOf("tt1" to inputs("a"), "tt2" to inputs("b"))
        assertEquals(setOf("tt1", "tt2"), pending(first))
        resolve("tt1", first, fullyWatched = true)
        resolve("tt2", first, fullyWatched = false)

        assertTrue(pending(first, fullyWatched = setOf("tt1")).isEmpty())
        assertTrue(memo.isComplete(first.keys))

        val changed = first + ("tt2" to inputs("b", "c"))
        assertEquals(setOf("tt2"), pending(changed, fullyWatched = setOf("tt1")))
    }

    @Test
    fun everySeriesIsLoadedOnceMoreOnTheNextDay() {
        val today = mapOf("tt1" to inputs("a"))
        pending(today)
        resolve("tt1", today, fullyWatched = false)

        assertEquals(setOf("tt1"), pending(mapOf("tt1" to inputs("a").copy(todayIsoDate = "2027-01-02"))))
    }

    @Test
    fun aBadgeChangedElsewhereIsWorkedOutAgain() {
        val series = mapOf("tt1" to inputs("a"))
        pending(series)
        resolve("tt1", series, fullyWatched = true)

        assertEquals(setOf("tt1"), pending(series, fullyWatched = emptySet()))
    }

    @Test
    fun aSeriesThatCannotBeLoadedIsNotAskedForOnEveryVisit() {
        val series = mapOf("tt1" to inputs("a"))
        assertEquals(setOf("tt1"), pending(series, now = 0L))
        memo.recordFailed(scope, "tt1", series.getValue("tt1"), nowEpochMs = 0L)
        assertEquals(setOf("tt1"), pending(series, now = 10L))
        memo.recordFailed(scope, "tt1", series.getValue("tt1"), nowEpochMs = 10L)

        assertTrue(pending(series, now = 500L).isEmpty())
        assertFalse(memo.isComplete(series.keys))
        assertEquals(setOf("tt1"), pending(series, now = 1_010L))
    }

    @Test
    fun anotherProfileOrSourceStartsAnew() {
        val series = mapOf("tt1" to inputs("a"))
        pending(series)
        resolve("tt1", series, fullyWatched = false)

        val other = memo.pending(scope.copy(profileId = 2), series, emptySet(), nowEpochMs = 0L)
        assertEquals(setOf("tt1"), other)
        // A result of the previous profile that arrives late is ignored.
        resolve("tt1", series, fullyWatched = true)
        assertFalse(memo.isComplete(series.keys))
    }

    @Test
    fun inputsHoldTheMarksAndFinishedVideosOfTheirSeriesOnly() {
        val inputs = watchedBadgeInputs(
            seriesIds = setOf("tt1", "tmdb:5"),
            watchedKeys = setOf("series:tt1:1:1", "series:tmdb:5:1:2", "movie:tt9:-1:-1"),
            progressEntries = listOf(progress("tt1", positionMs = 1_000L), progress("tmdb:5", positionMs = 100L)),
            todayIsoDate = "2027-01-01",
        )

        assertEquals(setOf("series:tt1:1:1"), inputs.getValue("tt1").watchedKeys)
        assertEquals(setOf("tt1:1:3"), inputs.getValue("tt1").completedVideoIds)
        assertEquals(setOf("series:tmdb:5:1:2"), inputs.getValue("tmdb:5").watchedKeys)
        assertTrue(inputs.getValue("tmdb:5").completedVideoIds.isEmpty())
    }

    private fun pending(
        inputs: Map<String, WatchedBadgeInputs>,
        fullyWatched: Set<String> = emptySet(),
        now: Long = 0L,
    ) = memo.pending(scope, inputs, fullyWatched, now)

    private fun resolve(contentId: String, inputs: Map<String, WatchedBadgeInputs>, fullyWatched: Boolean) =
        memo.recordResolved(scope, contentId, inputs.getValue(contentId), contentId, fullyWatched)

    private fun inputs(vararg keys: String) = WatchedBadgeInputs(
        todayIsoDate = "2027-01-01",
        watchedKeys = keys.toSet(),
        completedVideoIds = emptySet(),
    )

    private fun progress(contentId: String, positionMs: Long) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = contentId,
        parentMetaType = "series",
        videoId = "$contentId:1:3",
        title = "Show",
        seasonNumber = 1,
        episodeNumber = 3,
        lastPositionMs = positionMs,
        durationMs = 1_000L,
        lastUpdatedEpochMs = 1L,
    )
}
