package com.nuvio.app.features.tv

import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchNextPolicyTest {
    private fun entry(
        id: String,
        type: String = "movie",
        title: String = "Title $id",
        season: Int? = null,
        episode: Int? = null,
        updatedAt: Long = 1_000L,
        poster: String? = "https://img.example/$id.jpg",
    ) = WatchProgressEntry(
        contentType = if (season != null) "series" else type,
        parentMetaId = id,
        parentMetaType = type,
        videoId = if (season != null) "$id:$season:$episode" else id,
        title = title,
        poster = poster,
        seasonNumber = season,
        episodeNumber = episode,
        episodeTitle = if (season != null) "Episode $episode" else null,
        lastPositionMs = 60_000L,
        durationMs = 3_600_000L,
        lastUpdatedEpochMs = updatedAt,
    )

    @Test
    fun `maps a movie`() {
        val program = assertNotNull(WatchNextPolicy.programFor(entry("tt1")))
        assertEquals("movie:tt1", program.providerId)
        assertEquals(false, program.isEpisode)
        assertEquals("Title tt1", program.title)
        assertNull(program.episodeTitle)
        assertNull(program.seasonNumber)
        assertEquals(60_000L, program.positionMs)
        assertEquals(3_600_000L, program.durationMs)
        assertEquals(1_000L, program.lastEngagementMs)
        assertEquals("https://img.example/tt1.jpg", program.posterUri)
        assertEquals("movie", program.deepLinkType)
        assertEquals("tt1", program.deepLinkId)
    }

    @Test
    fun `maps an episode with season and episode numbers under the series id`() {
        val program = assertNotNull(WatchNextPolicy.programFor(entry("tt2", type = "series", season = 2, episode = 5)))
        assertEquals("series:tt2", program.providerId)
        assertTrue(program.isEpisode)
        assertEquals("Title tt2", program.title)
        assertEquals("Episode 5", program.episodeTitle)
        assertEquals(2, program.seasonNumber)
        assertEquals(5, program.episodeNumber)
        assertEquals("series", program.deepLinkType)
    }

    @Test
    fun `drops non http posters and unroutable or unnamed items`() {
        assertNull(WatchNextPolicy.programFor(entry("tt3", poster = "file:///x.jpg"))?.posterUri)
        assertNull(WatchNextPolicy.programFor(entry("tt3", poster = null))?.posterUri)
        assertNull(WatchNextPolicy.programFor(entry("tt4", type = "channel")))
        assertNull(WatchNextPolicy.programFor(entry("tt5", title = "tt5")))
        assertNull(WatchNextPolicy.programFor(entry("tt6", title = " ")))
    }

    @Test
    fun `select keeps the newest per title and caps the list`() {
        val entries = (1..15).map { entry("tt$it", updatedAt = it.toLong()) } +
            entry("tt15", type = "movie", title = "Older duplicate", updatedAt = 0L)
        val selected = WatchNextPolicy.select(entries)
        assertEquals(WatchNextPolicy.MAX_ITEMS, selected.size)
        assertEquals("movie:tt15", selected.first().providerId)
        assertEquals("Title tt15", selected.first().title)
        assertEquals(selected.map { it.providerId }.distinct(), selected.map { it.providerId })
    }

    @Test
    fun `plan inserts new, updates changed, skips unchanged and deletes departed titles`() {
        val unchanged = assertNotNull(WatchNextPolicy.programFor(entry("a")))
        val changedOld = assertNotNull(WatchNextPolicy.programFor(entry("b", updatedAt = 1L)))
        val changedNew = changedOld.copy(positionMs = 90_000L, lastEngagementMs = 2L)
        val fresh = assertNotNull(WatchNextPolicy.programFor(entry("c")))

        val plan = WatchNextPolicy.plan(
            current = listOf(unchanged, changedNew, fresh),
            published = mapOf("movie:a" to 1L, "movie:b" to 2L, "movie:gone" to 3L),
            lastSent = mapOf("movie:a" to unchanged, "movie:b" to changedOld),
        )

        assertEquals(listOf(fresh), plan.inserts)
        assertEquals(listOf(2L to changedNew), plan.updates)
        assertEquals(listOf("movie:gone" to 3L), plan.deletes)
    }

    @Test
    fun `after a restart every published row is refreshed once`() {
        val a = assertNotNull(WatchNextPolicy.programFor(entry("a")))
        val plan = WatchNextPolicy.plan(listOf(a), published = mapOf("movie:a" to 7L), lastSent = emptyMap())
        assertEquals(listOf(7L to a), plan.updates)
        assertTrue(plan.inserts.isEmpty())
    }

    @Test
    fun `a row removed outside the app is re-inserted only when its values change`() {
        val a = assertNotNull(WatchNextPolicy.programFor(entry("a")))
        val same = WatchNextPolicy.plan(listOf(a), published = emptyMap(), lastSent = mapOf("movie:a" to a))
        assertTrue(same.isEmpty)

        val progressed = a.copy(positionMs = 120_000L, lastEngagementMs = 5_000L)
        val changed = WatchNextPolicy.plan(listOf(progressed), published = emptyMap(), lastSent = mapOf("movie:a" to a))
        assertEquals(listOf(progressed), changed.inserts)
    }

    @Test
    fun `an empty list removes every published row`() {
        val plan = WatchNextPolicy.plan(emptyList(), published = mapOf("movie:a" to 1L, "series:b" to 2L), lastSent = emptyMap())
        assertEquals(setOf("movie:a" to 1L, "series:b" to 2L), plan.deletes.toSet())
        assertTrue(plan.inserts.isEmpty() && plan.updates.isEmpty())
    }

    @Test
    fun aTitleStillInProgressKeepsItsRowWhileItCannotBeShown() {
        val plan = WatchNextPolicy.plan(
            current = emptyList(),
            published = mapOf("movie:a" to 1L, "series:b" to 2L),
            lastSent = emptyMap(),
            keepIds = setOf("series:b"),
        )
        assertEquals(listOf("movie:a" to 1L), plan.deletes)
    }
}
