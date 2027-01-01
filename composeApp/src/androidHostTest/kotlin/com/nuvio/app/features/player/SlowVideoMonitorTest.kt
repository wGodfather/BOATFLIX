package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SlowVideoMonitorTest {
    private fun SlowVideoMonitor.feed(seconds: Int, droppedPerSecond: Int, behind: Double? = 0.0, steady: Boolean = true): Int {
        var reports = 0
        repeat(seconds) {
            dropped += droppedPerSecond
            if (tick(steady, dropped, framesPerSecond = 24.0, behindSoundSeconds = behind)) reports++
        }
        return reports
    }

    private var dropped = 0

    @Test
    fun `a video that loses more than a quarter of its frames is reported once`() {
        assertEquals(1, SlowVideoMonitor().feed(seconds = 60, droppedPerSecond = 10))
    }

    @Test
    fun `a picture far behind the sound is reported too`() {
        assertEquals(1, SlowVideoMonitor().feed(seconds = 30, droppedPerSecond = 0, behind = -3.0))
    }

    @Test
    fun `a few lost frames are normal`() {
        assertEquals(0, SlowVideoMonitor().feed(seconds = 120, droppedPerSecond = 2))
    }

    @Test
    fun `a short hitch and a pause do not add up`() {
        val monitor = SlowVideoMonitor()
        repeat(5) {
            assertEquals(0, monitor.feed(seconds = 6, droppedPerSecond = 20))
            assertEquals(0, monitor.feed(seconds = 1, droppedPerSecond = 0, steady = false))
        }
    }

    @Test
    fun `missing values never lead to a report`() {
        val monitor = SlowVideoMonitor()
        repeat(30) { assertFalse(monitor.tick(true, null, null, null)) }
    }
}
