package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoatflixIntroTimingTest {
    private val ms = 1_000_000L

    /** Runs the intro clock over the given frame intervals (ms) and returns elapsed nanos. */
    private fun run(vararg frameMillis: Long): Long =
        frameMillis.fold(0L) { elapsed, frame -> BoatflixIntroTiming.advance(elapsed, frame * ms) }

    @Test fun steadyFramesFollowRealTime() {
        val elapsed = run(*LongArray(60) { 16L })
        assertEquals(960L * ms, elapsed)
    }

    @Test fun aStalledFrameAdvancesTheIntroByAtMostOneStep() {
        val beforeStall = run(16L, 16L)
        val afterStall = BoatflixIntroTiming.advance(beforeStall, 1_200L * ms)
        assertEquals(beforeStall + BoatflixIntroTiming.MaxFrameStepNanos, afterStall)
        assertTrue(BoatflixIntroTiming.revealProgress(afterStall) < 0.06f)
    }

    @Test fun aClockGoingBackwardsNeverRewindsTheIntro() {
        assertEquals(500L * ms, BoatflixIntroTiming.advance(500L * ms, -40L * ms))
    }

    @Test fun theIntroEndsExactlyAtItsTotalLength() {
        val total = BoatflixIntroTiming.TotalMillis * ms
        assertEquals(2810L, BoatflixIntroTiming.TotalMillis)
        assertFalse(BoatflixIntroTiming.isFinished(total - 1))
        assertTrue(BoatflixIntroTiming.isFinished(total))
        assertEquals(total, BoatflixIntroTiming.advance(total - ms, 50L * ms))
    }

    @Test fun revealThenHoldThenFade() {
        val tolerance = 0.001f
        assertEquals(0f, BoatflixIntroTiming.revealProgress(0L), tolerance)
        assertEquals(0.5f, BoatflixIntroTiming.revealProgress(1275L * ms), tolerance)
        assertEquals(1f, BoatflixIntroTiming.revealProgress(BoatflixIntroTiming.RevealMillis * ms), tolerance)
        assertEquals(1f, BoatflixIntroTiming.opacity(0L), tolerance)
        assertEquals(1f, BoatflixIntroTiming.opacity((BoatflixIntroTiming.RevealMillis + BoatflixIntroTiming.HoldMillis) * ms), tolerance)
        assertEquals(0.5f, BoatflixIntroTiming.opacity(2720L * ms), tolerance)
        assertEquals(0f, BoatflixIntroTiming.opacity(BoatflixIntroTiming.TotalMillis * ms), tolerance)
    }

    @Test fun soundJoinsOnlyNearTheStart() {
        assertTrue(BoatflixIntroTiming.soundMayStart(0L))
        assertTrue(BoatflixIntroTiming.soundMayStart(BoatflixIntroTiming.SoundStartBudgetMillis))
        assertFalse(BoatflixIntroTiming.soundMayStart(BoatflixIntroTiming.SoundStartBudgetMillis + 1))
    }
}
