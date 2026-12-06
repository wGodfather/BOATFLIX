package com.nuvio.app.features.watching.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TraktHistoryWritePolicyTest {
    @Test
    fun rateLimitedWrite_isRetriedOnceAfterRetryAfter() {
        assertEquals(2_000L, traktHistoryWriteRetryDelayMs(status = 429, attempt = 0, retryAfterSeconds = "2"))
        assertNull(traktHistoryWriteRetryDelayMs(status = 429, attempt = 1, retryAfterSeconds = "2"))
    }

    @Test
    fun rateLimitedWrite_withoutRetryAfter_usesTheBoundedBackoff() {
        assertEquals(1_000L, traktHistoryWriteRetryDelayMs(status = 429, attempt = 0, retryAfterSeconds = null))
        assertEquals(60_000L, traktHistoryWriteRetryDelayMs(status = 429, attempt = 0, retryAfterSeconds = "3600"))
    }

    @Test
    fun otherStatuses_areNotRetried() {
        listOf(200, 201, 401, 404, 500, 503).forEach { status ->
            assertNull(traktHistoryWriteRetryDelayMs(status = status, attempt = 0, retryAfterSeconds = "1"))
        }
    }

    @Test
    fun remapRetry_isSkippedForAuthAndRateLimitOnly() {
        assertTrue(shouldSkipTraktHistoryRemapRetry(401))
        assertTrue(shouldSkipTraktHistoryRemapRetry(429))
        assertFalse(shouldSkipTraktHistoryRemapRetry(null))
        assertFalse(shouldSkipTraktHistoryRemapRetry(200))
        assertFalse(shouldSkipTraktHistoryRemapRetry(500))
    }
}
