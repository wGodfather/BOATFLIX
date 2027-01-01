package com.nuvio.app.features.addons

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ManifestFetchRetryTest {
    @Test fun `succeeds after transient failures with the configured waits`() = runBlocking {
        val waits = mutableListOf<Long>()
        var calls = 0
        val result = retryManifestFetch(backoffMs = listOf(10L, 20L), wait = { waits += it }) {
            calls++
            if (calls < 3) error("down")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, calls)
        assertEquals(listOf(10L, 20L), waits)
    }

    @Test fun `rethrows the last failure after the retries are used up`() = runBlocking {
        var calls = 0
        val error = assertFailsWith<IllegalStateException> {
            retryManifestFetch(backoffMs = listOf(1L, 1L), wait = {}) { calls++; error("down $calls") }
        }
        assertEquals(3, calls)
        assertEquals("down 3", error.message)
    }

    @Test fun `cancellation is not retried`() = runBlocking {
        var calls = 0
        assertFailsWith<CancellationException> {
            retryManifestFetch(backoffMs = listOf(1L, 1L), wait = {}) { calls++; throw CancellationException("stop") }
        }
        assertEquals(1, calls)
    }

    @Test fun `an addon without a manifest is asked again with growing pauses`() {
        val failed = ManagedAddon("failed", isRefreshing = false)
        val addons = listOf(failed, ManagedAddon("off", enabled = false, isRefreshing = false), ManagedAddon("busy", isRefreshing = true))
        assertEquals(listOf("failed"), addons.manifestsToRetry(emptyMap(), nowMs = 1_000_000L))
        fun retried(count: Int, ageMs: Long) = listOf(failed)
            .manifestsToRetry(mapOf("failed" to ManifestFailure(atMs = 10_000_000L, count = count)), nowMs = 10_000_000L + ageMs).isNotEmpty()
        assertFalse(retried(count = 1, ageMs = 29_999L))
        assertTrue(retried(count = 1, ageMs = 30_000L))
        assertFalse(retried(count = 3, ageMs = 119_999L))
        assertTrue(retried(count = 3, ageMs = 120_000L))
        assertFalse(retried(count = 50, ageMs = 3_599_999L))
        assertTrue(retried(count = 50, ageMs = 3_600_000L)) // Never more than an hour, never given up.
        assertTrue(retried(count = 50, ageMs = -1L)) // The clock was set back.
    }

    @Test fun `a manifest that failed before is waited for only briefly`() {
        val failures = mapOf("dead" to ManifestFailure(atMs = 0L, count = 2))
        val dead = ManagedAddon("dead", isRefreshing = true)
        assertEquals(FAILED_MANIFEST_WAIT_FOR_SOURCES_MS, listOf(dead).manifestWaitForSourcesMs(failures))
        assertEquals(MANIFEST_WAIT_FOR_SOURCES_MS, listOf(dead, ManagedAddon("new", isRefreshing = true)).manifestWaitForSourcesMs(failures))
    }

    @Test fun `a failure to build the error text falls back to the raw message`() = runBlocking {
        val error = IllegalStateException("HTTP 500")
        assertEquals("Localized", manifestFailureText(error) { "Localized" })
        assertEquals("HTTP 500", manifestFailureText(error) { throw IllegalStateException("no text resources") })
        assertFailsWith<CancellationException> { manifestFailureText(error) { throw CancellationException("stop") } }
        Unit
    }

    @Test fun `only an enabled addon without manifest that is refreshing counts as still loading`() {
        assertTrue(listOf(ManagedAddon("u", isRefreshing = true)).hasManifestsStillLoading())
        assertFalse(listOf(ManagedAddon("u", isRefreshing = false)).hasManifestsStillLoading())
        assertFalse(listOf(ManagedAddon("u", enabled = false, isRefreshing = true)).hasManifestsStillLoading())
    }
}
