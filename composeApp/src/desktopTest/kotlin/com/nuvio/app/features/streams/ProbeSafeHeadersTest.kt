package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProbeSafeHeadersTest {
    @Test fun `credential headers are stripped case-insensitively while benign headers stay`() {
        val headers = mapOf(
            "User-Agent" to "Nuvio/1.0",
            "Referer" to "https://example.invalid/",
            "Origin" to "https://example.invalid",
            "Accept" to "*/*",
            "Accept-Language" to "tr-TR",
            "Authorization" to "Bearer secret",
            "proxy-authorization" to "Basic c2VjcmV0",
            "COOKIE" to "session=abc",
            "Set-Cookie" to "session=abc",
        )
        val safe = probeSafeHeaders(headers)
        assertEquals(
            mapOf(
                "User-Agent" to "Nuvio/1.0",
                "Referer" to "https://example.invalid/",
                "Origin" to "https://example.invalid",
                "Accept" to "*/*",
                "Accept-Language" to "tr-TR",
            ),
            safe,
        )
        assertFalse(safe.values.any { it.contains("secret") || it.contains("session=") })
    }

    @Test fun `blank keys and header injection line breaks are dropped`() {
        val safe = probeSafeHeaders(
            mapOf(
                "" to "value",
                "Referer" to "https://example.invalid/\r\nAuthorization: Bearer leaked",
                "X-Bad\nKey" to "value",
                "User-Agent" to "ok",
            ),
        )
        assertEquals(mapOf("User-Agent" to "ok"), safe)
    }

    @Test fun `streams that need a credential header are flagged so the probe is skipped`() {
        assertTrue(requiresCredentialHeaders(mapOf("Referer" to "https://x/", " authorization " to "Bearer t")))
        assertTrue(requiresCredentialHeaders(mapOf("Cookie" to "a=b")))
        assertFalse(requiresCredentialHeaders(mapOf("Referer" to "https://x/", "User-Agent" to "ua")))
        assertFalse(requiresCredentialHeaders(mapOf("Authorization" to "   ")))
        assertFalse(requiresCredentialHeaders(emptyMap()))
    }
}
