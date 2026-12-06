package com.nuvio.app.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MemoryTrimPolicyTest {
    // Values of android.content.ComponentCallbacks2.TRIM_MEMORY_*.
    private val runningModerate = 5
    private val runningLow = 10
    private val runningCritical = 15
    private val uiHidden = 20
    private val background = 40
    private val moderate = 60
    private val complete = 80

    @Test
    fun `maps known levels to names and falls back for unknown values`() {
        assertEquals("RUNNING_LOW", MemoryTrimPolicy.levelName(runningLow))
        assertEquals("UI_HIDDEN", MemoryTrimPolicy.levelName(uiHidden))
        assertEquals("COMPLETE", MemoryTrimPolicy.levelName(complete))
        assertEquals("LOW_MEMORY", MemoryTrimPolicy.levelName(MemoryTrimPolicy.LEVEL_LOW_MEMORY))
        assertEquals("LEVEL_7", MemoryTrimPolicy.levelName(7))
    }

    @Test
    fun `foreground clears from running low upwards but not on moderate`() {
        assertFalse(MemoryTrimPolicy.shouldClearImageMemoryCache(runningModerate, foreground = true))
        assertTrue(MemoryTrimPolicy.shouldClearImageMemoryCache(runningLow, foreground = true))
        assertTrue(MemoryTrimPolicy.shouldClearImageMemoryCache(runningCritical, foreground = true))
    }

    @Test
    fun `hidden and background levels always clear`() {
        listOf(uiHidden, background, moderate, complete).forEach { level ->
            assertTrue(MemoryTrimPolicy.shouldClearImageMemoryCache(level, foreground = true), "level $level")
            assertTrue(MemoryTrimPolicy.shouldClearImageMemoryCache(level, foreground = false), "level $level")
        }
    }

    @Test
    fun `running levels do nothing when the app is not in the foreground`() {
        listOf(runningModerate, runningLow, runningCritical).forEach {
            assertFalse(MemoryTrimPolicy.shouldClearImageMemoryCache(it, foreground = false), "level $it")
        }
    }

    @Test
    fun `low memory callback always clears`() {
        assertTrue(MemoryTrimPolicy.shouldClearImageMemoryCache(MemoryTrimPolicy.LEVEL_LOW_MEMORY, foreground = false))
    }

    @Test
    fun `rate limiter allows one breadcrumb per level per interval`() {
        val limiter = MemoryTrimRateLimiter(30_000L)
        assertTrue(limiter.tryAcquire(runningLow, 1_000L))
        assertFalse(limiter.tryAcquire(runningLow, 20_000L))
        assertTrue(limiter.tryAcquire(runningCritical, 20_000L), "other levels are independent")
        assertFalse(limiter.tryAcquire(runningLow, 30_999L))
        assertTrue(limiter.tryAcquire(runningLow, 31_000L))
    }
}
