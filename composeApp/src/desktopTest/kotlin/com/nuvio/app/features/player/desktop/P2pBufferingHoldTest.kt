package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.desktop.P2pBufferingHold.Action
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class P2pBufferingHoldTest {
    private val duration = 7_200_000L

    private fun P2pBufferingHold.poll(
        now: Long,
        aheadMs: Long,
        stalled: Boolean,
        userPaused: Boolean = false,
        positionMs: Long = 100_000L,
        durationMs: Long = duration,
    ): Action = update(now, positionMs, positionMs + aheadMs, durationMs, stalled, userPaused)

    /** Stall at [start], buffer up to the current target, release. Returns the release time. */
    private fun P2pBufferingHold.stallAndRelease(start: Long): Long {
        assertEquals(Action.Hold, poll(start, aheadMs = 200L, stalled = true))
        assertEquals(Action.ReleaseAtTarget, poll(start + 1_000L, aheadMs = targetMs, stalled = false))
        return start + 1_000L
    }

    @Test fun `a stall holds playback until the buffer reaches the 10 s target`() {
        val hold = P2pBufferingHold()
        assertEquals(Action.None, hold.poll(0L, aheadMs = 5_000L, stalled = false))
        assertEquals(Action.Hold, hold.poll(500L, aheadMs = 200L, stalled = true))
        assertTrue(hold.isHolding)
        assertEquals(10_000L, hold.targetMs)
        assertEquals(Action.None, hold.poll(1_000L, aheadMs = 4_000L, stalled = false))
        assertEquals(Action.None, hold.poll(1_500L, aheadMs = 9_999L, stalled = false))
        assertEquals(Action.ReleaseAtTarget, hold.poll(2_000L, aheadMs = 10_000L, stalled = false))
        assertFalse(hold.isHolding)
    }

    @Test fun `the initial start holds before the file is open and releases at the target`() {
        val hold = P2pBufferingHold()
        assertEquals(Action.Hold, hold.poll(0L, aheadMs = 0L, stalled = true, positionMs = 0L, durationMs = 0L))
        // No duration yet: waiting for the file to open never counts as "not growing".
        assertEquals(Action.None, hold.poll(30_000L, aheadMs = 0L, stalled = true, positionMs = 0L, durationMs = 0L))
        assertEquals(Action.None, hold.poll(31_000L, aheadMs = 2_000L, stalled = false, positionMs = 0L))
        assertEquals(Action.ReleaseAtTarget, hold.poll(35_000L, aheadMs = 10_500L, stalled = false, positionMs = 0L))
    }

    @Test fun `repeated stalls escalate the target 10, 20, 30 and never beyond 30`() {
        val hold = P2pBufferingHold()
        var released = hold.stallAndRelease(0L)
        assertEquals(10_000L, hold.targetMs)
        assertEquals(Action.None, hold.poll(released + 500L, aheadMs = 9_000L, stalled = false))
        released = hold.stallAndRelease(released + 30_000L)
        assertEquals(20_000L, hold.targetMs)
        assertEquals(Action.None, hold.poll(released + 500L, aheadMs = 9_000L, stalled = false))
        released = hold.stallAndRelease(released + 59_000L)
        assertEquals(30_000L, hold.targetMs)
        assertEquals(Action.None, hold.poll(released + 500L, aheadMs = 9_000L, stalled = false))
        hold.stallAndRelease(released + 10_000L)
        assertEquals(30_000L, hold.targetMs)
    }

    @Test fun `a stall between one and two minutes after the release keeps the current target`() {
        val hold = P2pBufferingHold()
        var released = hold.stallAndRelease(0L)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        released = hold.stallAndRelease(released + 10_000L)
        assertEquals(20_000L, hold.targetMs)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        hold.stallAndRelease(released + 90_000L)
        assertEquals(20_000L, hold.targetMs)
    }

    @Test fun `two minutes without a stall reset the target to 10 s`() {
        val hold = P2pBufferingHold()
        var released = hold.stallAndRelease(0L)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        released = hold.stallAndRelease(released + 10_000L)
        assertEquals(20_000L, hold.targetMs)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        assertEquals(Action.Hold, hold.poll(released + 120_000L, aheadMs = 100L, stalled = true))
        assertEquals(10_000L, hold.targetMs)
    }

    @Test fun `a buffer that stops growing for 10 s releases the hold`() {
        val hold = P2pBufferingHold()
        assertEquals(Action.Hold, hold.poll(0L, aheadMs = 100L, stalled = true))
        assertEquals(Action.None, hold.poll(1_000L, aheadMs = 6_000L, stalled = false))
        assertEquals(Action.None, hold.poll(6_000L, aheadMs = 6_000L, stalled = false))
        assertEquals(Action.None, hold.poll(10_500L, aheadMs = 5_900L, stalled = false))
        assertEquals(Action.ReleaseNoGrowth, hold.poll(11_000L, aheadMs = 6_000L, stalled = false))
        assertFalse(hold.isHolding)
    }

    @Test fun `growth restarts the no-growth clock`() {
        val hold = P2pBufferingHold()
        hold.poll(0L, aheadMs = 100L, stalled = true)
        hold.poll(9_000L, aheadMs = 100L, stalled = false)
        assertEquals(Action.None, hold.poll(9_500L, aheadMs = 3_000L, stalled = false))
        assertEquals(Action.None, hold.poll(18_000L, aheadMs = 3_000L, stalled = false))
        assertEquals(Action.ReleaseNoGrowth, hold.poll(19_500L, aheadMs = 3_000L, stalled = false))
    }

    @Test fun `a buffer that reaches the end of the file releases the hold`() {
        val hold = P2pBufferingHold()
        val position = duration - 4_000L
        assertEquals(Action.Hold, hold.poll(0L, aheadMs = 100L, stalled = true, positionMs = position))
        assertEquals(Action.None, hold.poll(500L, aheadMs = 2_000L, stalled = false, positionMs = position))
        assertEquals(Action.ReleaseAtEnd, hold.poll(1_000L, aheadMs = 4_000L, stalled = false, positionMs = position))
    }

    @Test fun `a user pause during a hold ends the hold and the player stays paused`() {
        val hold = P2pBufferingHold()
        hold.poll(0L, aheadMs = 100L, stalled = true)
        hold.onUserPause()
        assertFalse(hold.isHolding)
        // Paused by the user: a stall never starts a hold and the buffer reaching the target never resumes.
        assertEquals(Action.None, hold.poll(500L, aheadMs = 100L, stalled = true, userPaused = true))
        assertEquals(Action.None, hold.poll(20_000L, aheadMs = 30_000L, stalled = false, userPaused = true))
    }

    @Test fun `user paused intent reported during a hold ends it without a resume`() {
        val hold = P2pBufferingHold()
        hold.poll(0L, aheadMs = 100L, stalled = true)
        assertEquals(Action.None, hold.poll(500L, aheadMs = 15_000L, stalled = false, userPaused = true))
        assertFalse(hold.isHolding)
    }

    @Test fun `a user play during a hold releases it immediately and the same stall is left to mpv`() {
        val hold = P2pBufferingHold()
        hold.poll(0L, aheadMs = 100L, stalled = true)
        assertEquals(Action.ReleaseByUser, hold.onUserPlay(1_000L))
        assertFalse(hold.isHolding)
        assertEquals(Action.None, hold.poll(1_500L, aheadMs = 300L, stalled = true))
        assertEquals(Action.None, hold.poll(2_000L, aheadMs = 1_500L, stalled = false))
        // A later, separate stall is held again.
        assertEquals(Action.Hold, hold.poll(5_000L, aheadMs = 100L, stalled = true))
    }

    @Test fun `pause then play during a hold leaves the still-stalled player to mpv`() {
        val hold = P2pBufferingHold()
        hold.poll(0L, aheadMs = 100L, stalled = true)
        hold.onUserPause()
        assertEquals(Action.None, hold.onUserPlay(1_000L))
        // Same stall, now playing by the user's choice: no new hold until playback has resumed.
        assertEquals(Action.None, hold.poll(1_500L, aheadMs = 300L, stalled = true))
        assertEquals(Action.None, hold.poll(2_000L, aheadMs = 1_500L, stalled = false))
        assertEquals(Action.Hold, hold.poll(5_000L, aheadMs = 100L, stalled = true))
    }

    @Test fun `the release of a seek hold does not escalate the next stall`() {
        val hold = P2pBufferingHold()
        hold.onSeek()
        assertEquals(Action.Hold, hold.poll(0L, aheadMs = 0L, stalled = true))
        assertEquals(Action.ReleaseAtTarget, hold.poll(3_000L, aheadMs = 10_000L, stalled = false))
        hold.poll(3_500L, aheadMs = 9_000L, stalled = false)
        assertEquals(Action.Hold, hold.poll(20_000L, aheadMs = 100L, stalled = true))
        assertEquals(10_000L, hold.targetMs)
    }

    @Test fun `a seek hold keeps the escalation of an earlier real stall`() {
        val hold = P2pBufferingHold()
        var released = hold.stallAndRelease(0L)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        released = hold.stallAndRelease(released + 10_000L)
        assertEquals(20_000L, hold.targetMs)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        hold.onSeek()
        assertEquals(Action.Hold, hold.poll(released + 5_000L, aheadMs = 0L, stalled = true))
        assertEquals(Action.ReleaseAtTarget, hold.poll(released + 8_000L, aheadMs = 20_000L, stalled = false))
        hold.poll(released + 8_500L, aheadMs = 9_000L, stalled = false)
        // 30 s after the real release (22 s after the seek release): escalates from the real release.
        assertEquals(Action.Hold, hold.poll(released + 30_000L, aheadMs = 100L, stalled = true))
        assertEquals(30_000L, hold.targetMs)
    }

    @Test fun `a user play outside a hold changes nothing`() {
        val hold = P2pBufferingHold()
        assertEquals(Action.None, hold.onUserPlay(0L))
        assertEquals(Action.Hold, hold.poll(500L, aheadMs = 100L, stalled = true))
    }

    @Test fun `a seek re-arms the hold without escalating the target`() {
        val hold = P2pBufferingHold()
        val released = hold.stallAndRelease(0L)
        hold.onSeek()
        assertEquals(Action.Hold, hold.poll(released + 500L, aheadMs = 0L, stalled = true))
        assertEquals(10_000L, hold.targetMs)
    }

    @Test fun `a seek during a hold restarts the growth measurement at the new position`() {
        val hold = P2pBufferingHold()
        hold.poll(0L, aheadMs = 100L, stalled = true)
        hold.poll(1_000L, aheadMs = 8_000L, stalled = false)
        hold.onSeek()
        assertEquals(Action.None, hold.poll(2_000L, aheadMs = 500L, stalled = true, positionMs = 900_000L))
        assertEquals(Action.None, hold.poll(11_500L, aheadMs = 500L, stalled = true, positionMs = 900_000L))
        assertTrue(hold.isHolding)
        assertEquals(Action.ReleaseNoGrowth, hold.poll(12_000L, aheadMs = 500L, stalled = true, positionMs = 900_000L))
    }

    @Test fun `reset drops a running hold and the escalation`() {
        val hold = P2pBufferingHold()
        val released = hold.stallAndRelease(0L)
        hold.poll(released + 500L, aheadMs = 9_000L, stalled = false)
        hold.poll(released + 1_000L, aheadMs = 100L, stalled = true)
        assertEquals(20_000L, hold.targetMs)
        hold.reset()
        assertFalse(hold.isHolding)
        assertEquals(10_000L, hold.targetMs)
        assertEquals(Action.Hold, hold.poll(released + 2_000L, aheadMs = 100L, stalled = true))
        assertEquals(10_000L, hold.targetMs)
    }
}
