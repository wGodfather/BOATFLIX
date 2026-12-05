package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class RecoveryStartPositionTest {
    @Test
    fun playedPositionWins() {
        assertEquals(90_000L, recoveryStartPositionMs(90_000L, 30_000L, hasError = true))
        assertEquals(90_000L, recoveryStartPositionMs(90_000L, 30_000L, hasError = false))
    }

    @Test
    fun afterAnErrorWithNothingPlayedThePendingStartIsKept() {
        assertEquals(30_000L, recoveryStartPositionMs(0L, 30_000L, hasError = true))
    }

    @Test
    fun withoutAnErrorSwitchingAtZeroStaysAtZero() {
        assertEquals(0L, recoveryStartPositionMs(0L, 30_000L, hasError = false))
    }

    @Test
    fun negativeValuesAreTreatedAsZero() {
        assertEquals(0L, recoveryStartPositionMs(-5L, -1L, hasError = true))
    }
}
