package com.nuvio.app.features.calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewEpisodesNoticeTest {
    private val hour = 60L * 60L * 1_000L
    private val day = 24L * hour
    private val now = 1_798_761_600_000L
    private val dateOf: (Long) -> String? = { epochMs -> (epochMs / day).toString() }

    @Test
    fun oneCheckPerDay() {
        assertTrue(isNewEpisodesCheckDue(0L, now, dateOf))
        assertFalse(isNewEpisodesCheckDue(now, now + hour, dateOf))
        assertTrue(isNewEpisodesCheckDue(now, now + day, dateOf))
    }

    @Test
    fun onlyEpisodesReleasedSinceTheLastCheckAreNew() {
        val episodes = listOf(
            episode(1, now - 3 * day),
            episode(2, now - hour),
            episode(3, now + hour),
        )
        assertEquals(listOf(2), newEpisodesSince(episodes, now - day, now) { false }.map { it.episode })
    }

    @Test
    fun theFirstCheckLooksBackOneDayAndALongBreakOneWeek() {
        val episodes = listOf(episode(1, now - 30 * day), episode(2, now - 5 * day), episode(3, now - hour))
        assertEquals(listOf(3), newEpisodesSince(episodes, 0L, now) { false }.map { it.episode })
        assertEquals(listOf(2, 3), newEpisodesSince(episodes, now - 60 * day, now) { false }.map { it.episode })
    }

    @Test
    fun watchedEpisodesAndTheSameShowUnderTwoIdsAreNotCounted() {
        val episodes = listOf(
            episode(1, now - hour),
            episode(2, now - hour),
            episode(2, now - hour).copy(seriesId = "tmdb:5"),
        )
        assertEquals(1, newEpisodesSince(episodes, 0L, now) { it.episode == 1 }.size)
    }

    private fun episode(number: Int, releaseEpochMs: Long) = CalendarEpisode(
        seriesId = "tt1",
        seriesType = "series",
        seriesName = "Show",
        poster = null,
        contentKey = "series:tt1",
        videoId = "tt1:1:$number",
        season = 1,
        episode = number,
        episodeTitle = null,
        releaseDateIso = "2027-01-01",
        releaseEpochMs = releaseEpochMs,
    )
}
