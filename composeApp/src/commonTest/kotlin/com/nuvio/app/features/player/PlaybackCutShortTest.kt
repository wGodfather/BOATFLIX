package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaybackCutShortTest {
    private fun ended(positionMs: Long, durationMs: Long) =
        PlayerPlaybackSnapshot(isLoading = false, isEnded = true, positionMs = positionMs, durationMs = durationMs)
            .withMpvEndChecked()

    @Test
    fun anEndInTheMiddleIsALostConnection() {
        val interrupted = ended(positionMs = 80 * 60_000L, durationMs = 120 * 60_000L)
        assertTrue(interrupted.isCutShort)
        assertFalse(interrupted.isEnded)
        assertTrue(ended(positionMs = 60_000L, durationMs = 600_000L).isCutShort)
    }

    @Test
    fun anEndNearTheEndIsAFinishedFilm() {
        val finished = ended(positionMs = 120 * 60_000L, durationMs = 120 * 60_000L)
        assertFalse(finished.isCutShort)
        assertTrue(finished.isEnded)
        assertFalse(ended(positionMs = 115 * 60_000L, durationMs = 120 * 60_000L).isCutShort)
        assertFalse(ended(positionMs = 1_000L, durationMs = 45_000L).isCutShort)
    }

    @Test
    fun withoutAKnownPositionOrDurationTheReportedEndCounts() {
        assertFalse(ended(positionMs = 80 * 60_000L, durationMs = 0L).isCutShort)
        assertFalse(ended(positionMs = 0L, durationMs = 120 * 60_000L).isCutShort)
    }

    @Test
    fun runningPlaybackIsNeverCutShort() {
        val running = PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, positionMs = 60_000L, durationMs = 600_000L)
        assertFalse(running.withMpvEndChecked().isCutShort)
    }
}
