package com.nuvio.app.core.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import coil3.SingletonImageLoader
import io.sentry.Breadcrumb
import io.sentry.Sentry
import io.sentry.SentryLevel
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Responds to system memory pressure conservatively: clears only the Coil memory cache (never the
 * disk cache, player or P2P engine) and leaves a rate-limited breadcrumb for later diagnosis.
 */
internal object MemoryPressureReporter {
    private const val TAG = "MemoryPressure"

    private val registered = AtomicBoolean(false)
    private val limiter = MemoryTrimRateLimiter()

    fun register(application: Application) {
        if (!registered.compareAndSet(false, true)) return
        application.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) = handle(application, level)
            override fun onLowMemory() = handle(application, MemoryTrimPolicy.LEVEL_LOW_MEMORY)
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        })
    }

    private fun handle(application: Application, level: Int) {
        try {
            val foreground = isForeground()
            val levelName = MemoryTrimPolicy.levelName(level)
            val cleared = MemoryTrimPolicy.shouldClearImageMemoryCache(level, foreground) &&
                clearImageMemoryCache(application)
            if (!limiter.tryAcquire(level, SystemClock.elapsedRealtime())) return
            val state = if (foreground) "foreground" else "background"
            Log.i(TAG, "trim level=$levelName state=$state image_memory_cache_cleared=$cleared")
            if (!Sentry.isEnabled()) return
            val breadcrumb = Breadcrumb()
            breadcrumb.setCategory("memory.trim")
            breadcrumb.setMessage("Trim memory: $levelName ($state)")
            breadcrumb.setLevel(SentryLevel.WARNING)
            breadcrumb.setData("level", levelName)
            breadcrumb.setData("state", state)
            breadcrumb.setData("image_memory_cache_cleared", cleared)
            Sentry.addBreadcrumb(breadcrumb)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to handle memory trim", t)
        }
    }

    private fun clearImageMemoryCache(application: Application): Boolean =
        try {
            SingletonImageLoader.get(application).memoryCache?.clear()
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to clear image memory cache", t)
            false
        }

    private fun isForeground(): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }
}
