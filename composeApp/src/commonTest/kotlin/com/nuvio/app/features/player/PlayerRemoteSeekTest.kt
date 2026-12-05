package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerRemoteSeekTest {
    @Test
    fun `seek step grows while the key is held`() {
        assertEquals(10_000L, remoteSeekStepMs(0))
        assertEquals(10_000L, remoteSeekStepMs(19))
        assertEquals(20_000L, remoteSeekStepMs(20))
        assertEquals(20_000L, remoteSeekStepMs(59))
        assertEquals(30_000L, remoteSeekStepMs(60))
        assertEquals(30_000L, remoteSeekStepMs(200))
    }

    @Test
    fun `separate presses each count as a fresh press`() {
        val counter = HeldKeyRepeatCounter<String>()
        repeat(3) {
            assertEquals(0, counter.onKeyDown("right"))
            counter.onKeyUp("right")
            assertEquals(0, counter.repeatCount)
        }
    }

    @Test
    fun `held key counts its repeats until released`() {
        val counter = HeldKeyRepeatCounter<String>()
        assertEquals(0, counter.onKeyDown("right"))
        assertEquals(1, counter.onKeyDown("right"))
        assertEquals(2, counter.onKeyDown("right"))
        assertEquals(2, counter.repeatCount)
        counter.onKeyUp("right")
        assertEquals(0, counter.onKeyDown("right"))
    }

    @Test
    fun `another key restarts the count and a stale key up does not reset it`() {
        val counter = HeldKeyRepeatCounter<String>()
        counter.onKeyDown("right")
        counter.onKeyDown("right")
        assertEquals(0, counter.onKeyDown("left"))
        assertEquals(1, counter.onKeyDown("left"))
        counter.onKeyUp("right")
        assertEquals(2, counter.onKeyDown("left"))
    }
}
