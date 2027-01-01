package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.tracking.WatchProgressSource
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrackerReturnRefreshTest {
    private val simkl = WatchProgressSourceTransitionState(
        effectiveSource = WatchProgressSource.SIMKL,
        lastRefreshSucceeded = true,
    )
    private val start = 10_000_000L
    private val minute = 60_000L

    @Test
    fun trackerIsRefreshedOnAReturnAfterFiveMinutes() {
        assertFalse(shouldRefreshTrackerOnReturn(simkl, start, start + 4 * minute))
        assertTrue(shouldRefreshTrackerOnReturn(simkl, start, start + 5 * minute))
    }

    @Test
    fun aFailedRefreshIsRepeatedSooner() {
        val failed = simkl.copy(lastRefreshSucceeded = false)
        assertFalse(shouldRefreshTrackerOnReturn(failed, start, start + minute / 2))
        assertTrue(shouldRefreshTrackerOnReturn(failed, start, start + minute))
    }

    @Test
    fun nothingHappensWithoutATrackerWhileRefreshingOrBeforeTheFirstRefresh() {
        val later = start + 60 * minute
        assertFalse(
            shouldRefreshTrackerOnReturn(simkl.copy(effectiveSource = WatchProgressSource.NUVIO_SYNC), start, later),
        )
        assertFalse(shouldRefreshTrackerOnReturn(simkl.copy(isRefreshing = true), start, later))
        assertFalse(shouldRefreshTrackerOnReturn(simkl, lastAttemptAtEpochMs = null, nowEpochMs = later))
    }

    @Test
    fun aClockSetBackDoesNotStopTheRefresh() {
        assertTrue(shouldRefreshTrackerOnReturn(simkl, start, start - 60 * minute))
    }
}
