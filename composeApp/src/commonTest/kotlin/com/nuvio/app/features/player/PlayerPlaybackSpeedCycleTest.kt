package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerPlaybackSpeedCycleTest {
    @Test
    fun `cycle goes faster from 1x then slow speeds then back to 1x`() {
        val visited = generateSequence(1f) { nextPlaybackSpeed(it) }.take(7).toList()
        assertEquals(listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f, 1f), visited)
    }

    @Test
    fun `speed outside the cycle continues with the next faster one`() {
        assertEquals(1.25f, nextPlaybackSpeed(1.1f))
        assertEquals(1f, nextPlaybackSpeed(0.3f))
        assertEquals(1f, nextPlaybackSpeed(3f))
    }

    @Test
    fun `new controller gets the session speed unless it is 1x`() {
        assertNull(playbackSpeedForNewController(1f))
        assertEquals(0.5f, playbackSpeedForNewController(0.5f))
        assertEquals(2f, playbackSpeedForNewController(2f))
    }
}
