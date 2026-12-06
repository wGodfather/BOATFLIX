package com.nuvio.app.core.diagnostics

/**
 * Pure decision logic for [MemoryPressureReporter]. Takes plain ints/longs so it can be host-tested
 * without Android. Levels are the values of android.content.ComponentCallbacks2.TRIM_MEMORY_*.
 */
internal object MemoryTrimPolicy {
    /** Pseudo level used for ComponentCallbacks2.onLowMemory (no level is delivered there). */
    const val LEVEL_LOW_MEMORY = -1

    const val BREADCRUMB_INTERVAL_MS = 30_000L

    private const val RUNNING_MODERATE = 5
    private const val RUNNING_LOW = 10
    private const val RUNNING_CRITICAL = 15
    private const val UI_HIDDEN = 20
    private const val BACKGROUND = 40
    private const val MODERATE = 60
    private const val COMPLETE = 80

    fun levelName(level: Int): String = when (level) {
        LEVEL_LOW_MEMORY -> "LOW_MEMORY"
        RUNNING_MODERATE -> "RUNNING_MODERATE"
        RUNNING_LOW -> "RUNNING_LOW"
        RUNNING_CRITICAL -> "RUNNING_CRITICAL"
        UI_HIDDEN -> "UI_HIDDEN"
        BACKGROUND -> "BACKGROUND"
        MODERATE -> "MODERATE"
        COMPLETE -> "COMPLETE"
        else -> "LEVEL_$level"
    }

    /**
     * True when the image loader's memory cache should be cleared: running-low or worse while in the
     * foreground, and the UI-hidden/background levels regardless of state.
     */
    fun shouldClearImageMemoryCache(level: Int, foreground: Boolean): Boolean = when {
        level == LEVEL_LOW_MEMORY -> true
        level >= UI_HIDDEN -> true
        level >= RUNNING_LOW -> foreground
        else -> false
    }
}

/** Allows at most one breadcrumb per level within [intervalMs]. Thread-safe; clock is injected. */
internal class MemoryTrimRateLimiter(private val intervalMs: Long = MemoryTrimPolicy.BREADCRUMB_INTERVAL_MS) {
    private val lastAllowedAtMs = HashMap<Int, Long>()

    @Synchronized
    fun tryAcquire(level: Int, nowMs: Long): Boolean {
        val last = lastAllowedAtMs[level]
        if (last != null && nowMs - last in 0 until intervalMs) return false
        lastAllowedAtMs[level] = nowMs
        return true
    }
}
