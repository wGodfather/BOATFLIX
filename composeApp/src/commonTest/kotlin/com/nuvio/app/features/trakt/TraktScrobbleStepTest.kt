package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TraktScrobbleStepTest {

    @Test
    fun `success and conflict count as sent`() {
        assertEquals(TraktScrobbleStep.Sent, step("start", 201))
        assertEquals(TraktScrobbleStep.Sent, step("stop", 409))
    }

    @Test
    fun `401 refreshes once then gives up`() {
        assertEquals(TraktScrobbleStep.RefreshAndRetry, step("pause", 401))
        assertEquals(TraktScrobbleStep.GiveUp, step("pause", 401, hasRetriedUnauthorized = true))
    }

    @Test
    fun `429 waits for Retry-After`() {
        assertEquals(TraktScrobbleStep.Retry(2_000L), step("start", 429, retryAfter = "2"))
        assertEquals(TraktScrobbleStep.Retry(1_000L), step("stop", 429, retryAfter = " 1 ", attempt = 2))
    }

    @Test
    fun `429 without Retry-After uses the default backoff`() {
        assertEquals(TraktScrobbleStep.Retry(1_500L), step("pause", 429))
        assertEquals(TraktScrobbleStep.Retry(1_500L), step("stop", 429, retryAfter = "Wed, 21 Oct 2026 07:28:00 GMT"))
    }

    @Test
    fun `429 with an oversized Retry-After drops the event`() {
        assertEquals(TraktScrobbleStep.GiveUp, step("stop", 429, retryAfter = "120"))
        assertEquals(TraktScrobbleStep.GiveUp, step("stop", 429, retryAfter = "99999999999999999"))
        assertEquals(
            TraktScrobbleStep.Retry(TRAKT_SCROBBLE_MAX_RATE_LIMIT_WAIT_MS),
            step("stop", 429, retryAfter = "5"),
        )
    }

    @Test
    fun `429 stops after the attempt budget`() {
        assertEquals(TraktScrobbleStep.GiveUp, step("start", 429, retryAfter = "1", attempt = 2))
        assertEquals(TraktScrobbleStep.GiveUp, step("stop", 429, retryAfter = "1", attempt = 3))
    }

    @Test
    fun `only stop retries server and transport failures`() {
        assertEquals(TraktScrobbleStep.Retry(5_000L), step("stop", 503))
        assertEquals(TraktScrobbleStep.Retry(3_000L), step("stop", 500, attempt = 2))
        assertEquals(TraktScrobbleStep.Retry(1_500L), step("stop", null))
        assertEquals(TraktScrobbleStep.GiveUp, step("stop", null, attempt = 3))
        assertEquals(TraktScrobbleStep.GiveUp, step("start", 503))
        assertEquals(TraktScrobbleStep.GiveUp, step("pause", null))
        assertEquals(TraktScrobbleStep.GiveUp, step("stop", 404))
    }

    @Test
    fun `Retry-After parsing is shared with the watched snapshot client`() {
        assertEquals(3_000L, parseTraktRetryAfterMs("3"))
        assertEquals(0L, parseTraktRetryAfterMs("-4"))
        assertNull(parseTraktRetryAfterMs(null))
        assertNull(parseTraktRetryAfterMs("soon"))
        assertEquals(60_000L, traktWatchedRetryDelayMs(attempt = 0, retryAfterSeconds = "600"))
        assertEquals(2_000L, traktWatchedRetryDelayMs(attempt = 1, retryAfterSeconds = null))
        assertEquals("7", mapOf("Retry-After" to "7").traktRetryAfterHeader())
    }

    private fun step(
        action: String,
        status: Int?,
        retryAfter: String? = null,
        attempt: Int = 1,
        hasRetriedUnauthorized: Boolean = false,
    ): TraktScrobbleStep = traktScrobbleStep(
        action = action,
        status = status,
        retryAfter = retryAfter,
        attempt = attempt,
        hasRetriedUnauthorized = hasRetriedUnauthorized,
    )
}
