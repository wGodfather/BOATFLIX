package com.nuvio.app.features.details

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetailsFreshnessTest {
    private val minute = 60_000L

    @Test
    fun `complete details are kept for hours and incomplete ones are asked for again soon`() {
        assertTrue(isDetailsDataFresh(loadedAtMs = 0L, nowMs = 300 * minute, isComplete = true))
        assertFalse(isDetailsDataFresh(loadedAtMs = 0L, nowMs = 361 * minute, isComplete = true))
        assertTrue(isDetailsDataFresh(loadedAtMs = 0L, nowMs = 1 * minute, isComplete = false))
        assertFalse(isDetailsDataFresh(loadedAtMs = 0L, nowMs = 3 * minute, isComplete = false))
    }

    @Test
    fun `a clock that was set back does not keep details for ever`() {
        assertFalse(isDetailsDataFresh(loadedAtMs = 1_000 * minute, nowMs = 0L, isComplete = true))
    }

    @Test
    fun `cached parts expire`() {
        var now = 0L
        val cache = TimedLruCache<String, String>(maxSize = 2, nowMs = { now })
        cache.put("complete", "a")
        cache.put("partial", "b", isComplete = false)

        now = 5 * minute
        assertEquals("a", cache["complete"])
        assertNull(cache["partial"])

        now = 400 * minute
        assertNull(cache["complete"])
    }

    @Test
    fun `a quick result is published once`() = runTest {
        var interim = 0
        val result = runWithInterimResult(interimAfterMs = 700, publishInterim = { interim++ }) {
            delay(300)
            "complete"
        }

        assertEquals("complete", result)
        assertEquals(0, interim)
    }

    @Test
    fun `a slow result shows the interim page once meanwhile`() = runTest {
        var interim = 0
        val result = runWithInterimResult(interimAfterMs = 700, publishInterim = { interim++ }) {
            delay(5_000)
            assertEquals(1, interim)
            "complete"
        }

        assertEquals("complete", result)
        assertEquals(1, interim)
    }
}
