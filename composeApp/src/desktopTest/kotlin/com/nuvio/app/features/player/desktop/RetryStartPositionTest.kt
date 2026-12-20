package com.nuvio.app.features.player.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class RetryStartPositionTest {
    @Test
    fun retryResumesFromLastKnownPosition() {
        assertEquals(754_000L, retryStartPositionMs(lastKnownPositionMs = 754_000L, initialPositionMs = 10_000L))
    }

    @Test
    fun retryFallsBackToSessionStartWhenNothingPlayed() {
        assertEquals(10_000L, retryStartPositionMs(lastKnownPositionMs = 0L, initialPositionMs = 10_000L))
    }
}
