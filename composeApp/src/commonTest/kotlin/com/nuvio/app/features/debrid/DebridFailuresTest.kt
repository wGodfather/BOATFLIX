package com.nuvio.app.features.debrid

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DebridFailuresTest {
    @Test
    fun `a refusal says what the viewer can do about it`() {
        assertEquals(DirectDebridResolveResult.Unauthorized, debridFailure(401))
        assertEquals(DirectDebridResolveResult.Unauthorized, debridFailure(403, "PLAN_RESTRICTED_FEATURE"))
        assertEquals(DirectDebridResolveResult.Unauthorized, debridFailure(400, "BAD_TOKEN The token is invalid"))
        assertEquals(DirectDebridResolveResult.Unauthorized, debridFailure(200, "Not logged in."))
        assertEquals(DirectDebridResolveResult.LimitReached, debridFailure(429))
        assertEquals(DirectDebridResolveResult.LimitReached, debridFailure(400, "MONTHLY_LIMIT"))
        assertEquals(DirectDebridResolveResult.LimitReached, debridFailure(200, "Fair use limit reached!"))
        assertEquals(DirectDebridResolveResult.NotCached, debridFailure(409))
        assertEquals(DirectDebridResolveResult.NotCached, debridFailure(400, "Torrent is not cached"))
        assertEquals(DirectDebridResolveResult.Stale, debridFailure(404))
        // A broken service is not an expired link: asking every addon again would not help.
        assertEquals(DirectDebridResolveResult.Error, debridFailure(500))
        assertEquals(DirectDebridResolveResult.Error, debridFailure(400, "UNKNOWN_ERROR"))
    }

    @Test
    fun `the code in a Torbox envelope decides too`() {
        val refused = DebridApiResponse<TorboxEnvelopeDto<String>>(
            status = 400, body = TorboxEnvelopeDto(success = false, error = "COOLDOWN_LIMIT", detail = "Slow down"), rawBody = "")
        assertEquals(DirectDebridResolveResult.LimitReached, refused.torboxFailure())
        assertEquals(DirectDebridResolveResult.Error, refused.copy(status = 502, body = null).torboxFailure())
    }

    @Test
    fun `only an expired link reloads the sources and auto-play does it once`() {
        assertTrue(DirectDebridPlayableResult.Stale.callsForReload())
        assertFalse(DirectDebridPlayableResult.Stale.callsForReload(alreadyReloaded = true))
        for (refusal in listOf(DirectDebridPlayableResult.Unauthorized, DirectDebridPlayableResult.LimitReached,
            DirectDebridPlayableResult.FileNotFound, DirectDebridPlayableResult.NotCached,
            DirectDebridPlayableResult.MissingApiKey, DirectDebridPlayableResult.Error)) assertFalse(refusal.callsForReload())
    }
}
