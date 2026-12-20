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

    @Test fun `only an enabled addon without manifest that is refreshing counts as still loading`() {
        assertTrue(listOf(ManagedAddon("u", isRefreshing = true)).hasManifestsStillLoading())
        assertFalse(listOf(ManagedAddon("u", isRefreshing = false)).hasManifestsStillLoading())
        assertFalse(listOf(ManagedAddon("u", enabled = false, isRefreshing = true)).hasManifestsStillLoading())
    }
}
