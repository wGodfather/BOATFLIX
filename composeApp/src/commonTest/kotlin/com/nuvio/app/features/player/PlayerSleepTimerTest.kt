package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerSleepTimerTest {
    private val start = 1_000_000L

    @Test
    fun `default timer is off and never fires`() {
        val timer = PlayerSleepTimer()
        assertFalse(timer.isActive)
        assertFalse(timer.blocksAutomaticNextEpisode)
        assertNull(timer.remainingMs(start))
        assertFalse(timer.isExpired(start + 10 * 3_600_000L, playbackEnded = true))
    }

    @Test
    fun `button cycles through all options and back to off`() {
        var timer = PlayerSleepTimer()
        val visited = (1..6).map {
            timer = timer.next(start)
            timer.option
        }
        assertEquals(
            listOf(
                PlayerSleepTimerOption.Minutes15,
                PlayerSleepTimerOption.Minutes30,
                PlayerSleepTimerOption.Minutes45,
                PlayerSleepTimerOption.Minutes60,
                PlayerSleepTimerOption.EndOfEpisode,
                PlayerSleepTimerOption.Off,
            ),
            visited,
        )
        assertNull(timer.deadlineEpochMs)
    }

    @Test
    fun `minute timer counts down on a fake clock and fires at its deadline`() {
        val timer = PlayerSleepTimer().next(start).next(start) // 30 min
        assertEquals(PlayerSleepTimerOption.Minutes30, timer.option)
        assertEquals(30 * 60_000L, timer.remainingMs(start))
        assertEquals(60_000L, timer.remainingMs(start + 29 * 60_000L))
        assertFalse(timer.isExpired(start + 30 * 60_000L - 1, playbackEnded = false))
        assertTrue(timer.isExpired(start + 30 * 60_000L, playbackEnded = false))
        assertEquals(0L, timer.remainingMs(start + 31 * 60_000L))
        assertFalse(timer.blocksAutomaticNextEpisode)
    }

    @Test
    fun `pressing again restarts the countdown from the press`() {
        val first = PlayerSleepTimer().next(start)
        val later = start + 10 * 60_000L
        val second = first.next(later)
        assertEquals(PlayerSleepTimerOption.Minutes30, second.option)
        assertEquals(later + 30 * 60_000L, second.deadlineEpochMs)
    }

    @Test
    fun `end of episode waits for the item to end and blocks automatic next episode`() {
        var timer = PlayerSleepTimer()
        repeat(5) { timer = timer.next(start) }
        assertEquals(PlayerSleepTimerOption.EndOfEpisode, timer.option)
        assertTrue(timer.isActive)
        assertTrue(timer.blocksAutomaticNextEpisode)
        assertNull(timer.remainingMs(start))
        assertFalse(timer.isExpired(start + 5 * 3_600_000L, playbackEnded = false))
        assertTrue(timer.isExpired(start, playbackEnded = true))
    }

    @Test
    fun `remaining minutes round up`() {
        assertEquals(0, sleepTimerRemainingMinutes(0L))
        assertEquals(1, sleepTimerRemainingMinutes(1L))
        assertEquals(1, sleepTimerRemainingMinutes(60_000L))
        assertEquals(2, sleepTimerRemainingMinutes(60_001L))
        assertEquals(30, sleepTimerRemainingMinutes(30 * 60_000L))
    }
}
