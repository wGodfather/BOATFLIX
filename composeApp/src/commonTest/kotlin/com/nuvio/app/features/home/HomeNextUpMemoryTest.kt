package com.nuvio.app.features.home

import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watching.domain.WatchingContentRef
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeNextUpMemoryTest {
    private val source = WatchProgressSource.entries.first()
    private val finished = candidate("finished")
    private val running = candidate("running")

    private fun candidate(id: String) = CompletedSeriesCandidate(
        content = WatchingContentRef(type = "series", id = id),
        seasonNumber = 1,
        episodeNumber = 8,
        markedAtEpochMs = 1L,
    )

    private fun inputs(
        today: String = "2027-01-01",
        progress: List<WatchProgressEntry> = emptyList(),
        watched: List<WatchedItem> = emptyList(),
        tracker: Boolean = false,
    ) = homeNextUpInputs(
        candidates = listOf(finished, running),
        progressEntries = progress,
        watchedItems = watched,
        todayIsoDate = today,
        preferFurthestEpisode = true,
        showUnairedNextUp = true,
        dismissedNextUpKeys = emptySet(),
        providerOwnsCompletedHistory = tracker,
    )

    private fun progress(id: String) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = id,
        parentMetaType = "series",
        videoId = "$id:1:8",
        title = id,
        seasonNumber = 1,
        episodeNumber = 8,
        lastPositionMs = 0L,
        durationMs = 0L,
        lastUpdatedEpochMs = 1L,
        isCompleted = true,
    )

    private fun watched(id: String, episode: Int) =
        WatchedItem(id = id, type = "series", name = id, season = 1, episode = episode, markedAtEpochMs = 1L)

    @Test
    fun `a finished series is looked up once and not on every return to Home`() {
        val memory = HomeNextUpMemory()
        memory.remember(1, source, "finished", inputs().getValue("finished"))

        assertEquals(setOf("finished"), memory.withoutNextUp(1, source, inputs()))
        assertTrue(memory.withoutNextUp(2, source, inputs()).isEmpty())
    }

    @Test
    fun `it is looked up again the next day and when its own history changes`() {
        val memory = HomeNextUpMemory()
        memory.remember(1, source, "finished", inputs().getValue("finished"))

        assertTrue(memory.withoutNextUp(1, source, inputs(today = "2027-01-02")).isEmpty())
        assertTrue(memory.withoutNextUp(1, source, inputs(progress = listOf(progress("finished")))).isEmpty())
        assertTrue(memory.withoutNextUp(1, source, inputs(watched = listOf(watched("finished", 7)))).isEmpty())
        assertEquals(
            setOf("finished"),
            memory.withoutNextUp(1, source, inputs(watched = listOf(watched("running", 3)))),
        )
    }

    @Test
    fun `with a tracker any change of the history counts`() {
        val memory = HomeNextUpMemory()
        memory.remember(1, source, "finished", inputs(tracker = true).getValue("finished"))

        assertEquals(setOf("finished"), memory.withoutNextUp(1, source, inputs(tracker = true)))
        assertTrue(memory.withoutNextUp(1, source, inputs(progress = listOf(progress("other")), tracker = true)).isEmpty())
    }
}
