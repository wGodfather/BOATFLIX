package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.watched.WatchedItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ContinueWatchingRemovalTest {
    @Test
    fun removedSeriesIsDismissedForItsLastWatchedEpisode() {
        val keys = dismissKeys(
            progress = listOf(row(episode = 4, positionMs = 300L)),
            watched = listOf(mark(episode = 1, at = 10L), mark(episode = 3, at = 30L), mark(episode = 2, at = 20L)),
        )

        assertEquals(setOf(nextUpDismissKey(SHOW, 1, 3)), keys)
    }

    @Test
    fun trackerHistoryIsTheSeedWhenTheTrackerOwnsIt() {
        val keys = dismissKeys(
            progress = listOf(row(episode = 2, positionMs = 1_000L), row(episode = 3, positionMs = 300L)),
            watched = listOf(mark(episode = 9, at = 90L)),
            providerOwnsHistory = true,
        )

        assertEquals(setOf(nextUpDismissKey(SHOW, 1, 2)), keys)
    }

    @Test
    fun nothingToDismissWithoutAFinishedEpisodeOfThisShow() {
        assertEquals(emptySet(), dismissKeys(progress = listOf(row(episode = 1, positionMs = 300L)), watched = emptyList()))
        assertEquals(
            emptySet(),
            dismissKeys(progress = emptyList(), watched = listOf(mark(episode = 1, at = 10L).copy(id = "tt9"))),
        )
    }

    @Test
    fun undoBringsBackTheTrackerPositionAsALocalRow() {
        val stored = row(episode = 1, positionMs = 200L)
        val trackerOnly = row(episode = 2, positionMs = 0L).copy(
            durationMs = 0L,
            progressPercent = 40f,
            progressKey = "simkl-playback:7",
            source = WatchProgressSourceTraktPlayback,
        )
        val history = row(episode = 3, positionMs = 1_000L).copy(source = WatchProgressSourceTraktHistory)

        val restored = restorableProviderRemoval(
            storedRows = listOf(stored),
            shownRows = listOf(stored, trackerOnly, history),
        )

        assertEquals(listOf(1, 2), restored.map { it.episodeNumber })
        val trackerRow = restored.last()
        assertNull(trackerRow.progressKey)
        assertEquals(WatchProgressSourceLocal, trackerRow.source)
        assertEquals(40f, trackerRow.progressPercent)
    }

    @Test
    fun undoKeepsOneRowWhenTheStoredRowHasAnotherIdForTheSameEpisode() {
        val stored = row(episode = 1, positionMs = 200L).copy(parentMetaId = "tmdb:5", progressKey = "tmdb:5_s1e1")
        val shown = row(episode = 1, positionMs = 250L).copy(source = WatchProgressSourceTraktPlayback)

        val restored = restorableProviderRemoval(storedRows = listOf(stored), shownRows = listOf(shown))

        assertEquals(listOf(SHOW), restored.map { it.parentMetaId })
    }

    private fun dismissKeys(
        progress: List<WatchProgressEntry>,
        watched: List<WatchedItem>,
        providerOwnsHistory: Boolean = false,
    ) = nextUpDismissKeysForContent(
        contentId = SHOW,
        progressEntries = progress,
        watchedItems = watched,
        providerOwnsCompletedHistory = providerOwnsHistory,
        preferFurthestEpisode = true,
        nowEpochMs = 1_000L,
    )

    private fun row(episode: Int, positionMs: Long) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = SHOW,
        parentMetaType = "series",
        videoId = "$SHOW:1:$episode",
        title = "Show",
        seasonNumber = 1,
        episodeNumber = episode,
        lastPositionMs = positionMs,
        durationMs = 1_000L,
        lastUpdatedEpochMs = episode * 10L,
    )

    private fun mark(episode: Int, at: Long) = WatchedItem(
        id = SHOW,
        type = "series",
        name = "Show",
        season = 1,
        episode = episode,
        markedAtEpochMs = at,
    )

    private companion object {
        const val SHOW = "tt1"
    }
}
