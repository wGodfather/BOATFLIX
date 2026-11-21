package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.WatchProgressSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WatchProgressSourceProjectionTest {
    private val remoteSources = listOf(WatchProgressSource.TRAKT, WatchProgressSource.SIMKL)

    @Test
    fun `remote source keeps a newer local position over an older provider row`() {
        // Paused on this device at 25 min; the provider still has the older row (no pause scrobble
        // reached it: offline, failed call, or the app died first).
        val local = entry(parentMetaId = "tt1", updatedAt = 200L, positionMs = 1_500_000L)
        val remote = entry(parentMetaId = "tt1", updatedAt = 100L, positionMs = 0L, percent = 10f)

        remoteSources.forEach { source ->
            val projected = projectWatchProgressSourceEntries(
                source = source,
                nuvioEntries = listOf(local),
                providerEntries = listOf(remote),
            )

            assertEquals(listOf(local), projected)
            assertEquals(1_500_000L, projected.resolveProgressForVideo("tt1:1:1")?.lastPositionMs)
        }
    }

    @Test
    fun `remote source keeps local progress the provider does not have`() {
        val local = entry(parentMetaId = "tt-offline", updatedAt = 300L, positionMs = 600_000L)
        val remote = entry(parentMetaId = "tt-other", updatedAt = 100L)

        remoteSources.forEach { source ->
            val projected = projectWatchProgressSourceEntries(
                source = source,
                nuvioEntries = listOf(local),
                providerEntries = listOf(remote),
            )

            assertEquals(setOf(local, remote), projected.toSet())
            assertTrue(local.videoId in projected.continueWatchingEntries().map(WatchProgressEntry::videoId))
        }
    }

    @Test
    fun `remote source with nothing loaded still resumes and lists local progress`() {
        // After a restart with no connection the provider list stays empty until a refresh succeeds.
        val local = entry(parentMetaId = "tt1", updatedAt = 300L, positionMs = 600_000L)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = emptyList(),
        )

        assertEquals(600_000L, assertNotNull(projected.resolveProgressForVideo("tt1:1:1")).lastPositionMs)
        assertEquals(listOf("tt1:1:1"), projected.continueWatchingEntries().map(WatchProgressEntry::videoId))
    }

    @Test
    fun `newer provider row wins over an older local row`() {
        // Continued further on another device afterwards.
        val local = entry(parentMetaId = "tt1", updatedAt = 100L, positionMs = 300_000L)
        val remote = entry(parentMetaId = "tt1", updatedAt = 200L, positionMs = 0L, percent = 70f)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = listOf(remote),
        )

        assertEquals(listOf(remote), projected)
    }

    @Test
    fun `local row replaces a provider row for the same video under another content id`() {
        val local = entry(parentMetaId = "tmdb:55", videoId = "tt1:1:1", updatedAt = 200L, positionMs = 900_000L)
        val remote = entry(parentMetaId = "tt1", videoId = "tt1:1:1", updatedAt = 100L, percent = 5f)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = listOf(remote),
        )

        assertEquals(listOf(local), projected)
        // One logical row per video id remains, so the video lookup is not ambiguous.
        assertEquals(local, projected.resolveProgressForVideo("tt1:1:1"))
    }

    @Test
    fun `remote source keeps provider rows unchanged when there is no local progress`() {
        val providerEntries = listOf(entry(parentMetaId = "provider"))

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = emptyList(),
            providerEntries = providerEntries,
        )

        assertEquals(providerEntries, projected)
    }

    @Test
    fun `Nuvio source excludes every provider progress entry`() {
        val nuvioEntries = listOf(entry(parentMetaId = "nuvio"))
        val providerEntries = listOf(entry(parentMetaId = "provider"))

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.NUVIO_SYNC,
            nuvioEntries = nuvioEntries,
            providerEntries = providerEntries,
        )

        assertEquals(nuvioEntries, projected)
    }

    // Trakt lists titles under imdb; a title opened from a TMDB catalog is stored locally as tmdb:...
    private val matrixAliases = setOf("tt0133093", "tmdb:603", "trakt:481")
    private val gotAliases = setOf("tt0944947", "tmdb:1399", "trakt:1390")
    private val traktAliases: (String, Boolean) -> Set<String> = { contentId, isSeries ->
        when {
            isSeries && contentId in gotAliases -> gotAliases
            !isSeries && contentId in matrixAliases -> matrixAliases
            else -> emptySet()
        }
    }

    @Test
    fun `film stored under a tmdb id is one row with the provider imdb row`() {
        val local = movie(contentId = "tmdb:603", updatedAt = 200L, positionMs = 3_000_000L)
        val remote = movie(contentId = "tt0133093", updatedAt = 100L, positionMs = 0L, percent = 12f)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = listOf(remote),
            contentIdAliases = traktAliases,
        )

        val row = projected.single()
        assertEquals("tt0133093", row.parentMetaId)
        assertEquals("tt0133093", row.videoId)
        assertEquals(3_000_000L, row.lastPositionMs)
        // Still addresses the stored local row (removal, sync).
        assertEquals("tmdb:603", row.progressKey)
        assertEquals(row, projected.resolveProgressForVideo("tt0133093"))
    }

    @Test
    fun `newer provider row wins over a local row of the same film under another id`() {
        val local = movie(contentId = "tmdb:603", updatedAt = 100L, positionMs = 3_000_000L)
        val remote = movie(contentId = "tt0133093", updatedAt = 200L, positionMs = 0L, percent = 60f)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = listOf(remote),
            contentIdAliases = traktAliases,
        )

        assertEquals(listOf(remote), projected)
    }

    @Test
    fun `episodes of one show under tmdb and imdb ids give one continue watching card`() {
        val local = entry(parentMetaId = "tmdb:1399", episode = 3, updatedAt = 200L, positionMs = 900_000L)
        val remote = entry(parentMetaId = "tt0944947", episode = 2, updatedAt = 100L, positionMs = 0L, percent = 40f)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = listOf(remote),
            contentIdAliases = traktAliases,
        )

        assertEquals(setOf("tt0944947"), projected.map(WatchProgressEntry::parentMetaId).toSet())
        val card = projected.continueWatchingEntries().single()
        assertEquals("tt0944947:1:3", card.videoId)
        assertEquals(900_000L, card.lastPositionMs)
    }

    @Test
    fun `local id is kept when the provider does not list the title`() {
        // Offline after a restart: no provider rows, so nothing to line up with.
        val local = movie(contentId = "tmdb:603", updatedAt = 200L, positionMs = 3_000_000L)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = emptyList(),
            contentIdAliases = traktAliases,
        )

        assertEquals(listOf(local), projected)
    }

    @Test
    fun `a film is never lined up with a show that shares its tmdb number`() {
        val showAliases: (String, Boolean) -> Set<String> = { contentId, isSeries ->
            if (isSeries && contentId in setOf("tmdb:603", "tt9999999")) setOf("tmdb:603", "tt9999999") else emptySet()
        }
        val local = movie(contentId = "tmdb:603", updatedAt = 200L, positionMs = 3_000_000L)
        val remote = entry(parentMetaId = "tt9999999", updatedAt = 100L)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(local),
            providerEntries = listOf(remote),
            contentIdAliases = showAliases,
        )

        assertEquals(setOf(local, remote), projected.toSet())
    }

    @Test
    fun `finished local rows the provider does not know stay hidden`() {
        // E.g. history from before the provider was connected: no next-up seeds from it.
        val oldFinished = entry(parentMetaId = "tt-old", updatedAt = 50L, positionMs = 2_700_000L, completed = true)
        val remote = entry(parentMetaId = "tt-other", updatedAt = 100L)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(oldFinished),
            providerEntries = listOf(remote),
            contentIdAliases = traktAliases,
        )

        assertEquals(listOf(remote), projected)
    }

    @Test
    fun `finished local row replaces an older in progress provider row of the same episode`() {
        val finished = entry(parentMetaId = "tt1", updatedAt = 200L, positionMs = 2_700_000L, completed = true)
        val remote = entry(parentMetaId = "tt1", updatedAt = 100L, positionMs = 0L, percent = 40f)

        val projected = projectWatchProgressSourceEntries(
            source = WatchProgressSource.TRAKT,
            nuvioEntries = listOf(finished),
            providerEntries = listOf(remote),
        )

        assertEquals(listOf(finished), projected)
        assertTrue(projected.continueWatchingEntries().isEmpty())
    }

    private fun entry(
        parentMetaId: String,
        episode: Int = 1,
        videoId: String = "$parentMetaId:1:$episode",
        updatedAt: Long = 1L,
        positionMs: Long = 10_000L,
        percent: Float? = null,
        completed: Boolean = false,
    ): WatchProgressEntry = WatchProgressEntry(
        contentType = "series",
        parentMetaId = parentMetaId,
        parentMetaType = "series",
        videoId = videoId,
        title = parentMetaId,
        seasonNumber = 1,
        episodeNumber = episode,
        lastPositionMs = positionMs,
        durationMs = if (percent == null) 2_700_000L else 0L,
        lastUpdatedEpochMs = updatedAt,
        isCompleted = completed,
        progressPercent = percent,
    )

    private fun movie(
        contentId: String,
        updatedAt: Long,
        positionMs: Long,
        percent: Float? = null,
    ): WatchProgressEntry = WatchProgressEntry(
        contentType = "movie",
        parentMetaId = contentId,
        parentMetaType = "movie",
        videoId = contentId,
        title = contentId,
        lastPositionMs = positionMs,
        durationMs = if (percent == null) 8_160_000L else 0L,
        lastUpdatedEpochMs = updatedAt,
        progressPercent = percent,
    )
}
