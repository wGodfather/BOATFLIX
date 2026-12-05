package com.nuvio.app.core.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.nuvio.app.features.settings.SentrySettingsRepository
import io.sentry.Sentry
import io.sentry.SentryLevel
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Records why the previous app process exited (API 30+). Each exit is handled once: one logcat
 * line always, plus a Sentry message for abnormal reasons when crash reporting is enabled.
 * Must run after [SentryInitializer.start] so the diagnostics gate reflects the user setting.
 */
internal object ProcessExitReporter {
    private const val TAG = "ProcessExit"
    private const val PREFS_NAME = "nuvio_process_exit"
    private const val KEY_LAST_REPORTED_TIMESTAMP = "last_reported_exit_timestamp_ms"

    private val started = AtomicBoolean(false)

    fun reportPreviousExit(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        Thread({
            try {
                reportNow(appContext)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to read previous process exit reason", t)
            }
        }, "nuvio-process-exit").start()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun reportNow(context: Context) {
        val activityManager = context.getSystemService(ActivityManager::class.java) ?: return
        val latest = activityManager
            .getHistoricalProcessExitReasons(context.packageName, 0, 5)
            .maxByOrNull { it.timestamp }
            ?: return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastReported = prefs.getLong(KEY_LAST_REPORTED_TIMESTAMP, 0L)
        val diagnosticsEnabled = SentrySettingsRepository.isSupported &&
            SentrySettingsRepository.enabled.value &&
            Sentry.isEnabled()
        val decision = ProcessExitReasonPolicy.decide(
            reason = latest.reason,
            importance = latest.importance,
            timestampMs = latest.timestamp,
            lastReportedTimestampMs = lastReported,
            diagnosticsEnabled = diagnosticsEnabled,
        )
        if (!decision.isNew) return
        prefs.edit().putLong(KEY_LAST_REPORTED_TIMESTAMP, latest.timestamp).apply()

        val pssMb = latest.pss / 1024L
        val rssMb = latest.rss / 1024L
        val description = latest.description.orEmpty()
        Log.w(
            TAG,
            "previous_exit reason=${decision.reasonName} importance=${latest.importance} " +
                "pss_mb=$pssMb rss_mb=$rssMb timestamp_ms=${latest.timestamp} " +
                "process=${latest.processName} description=\"$description\" " +
                "sent_to_sentry=${decision.sendToSentry}",
        )
        if (!decision.sendToSentry) return

        Sentry.captureMessage("Previous process exit: ${decision.reasonName}", SentryLevel.WARNING) { scope ->
            scope.setTag("exit.reason", decision.reasonName)
            scope.setTag("exit.importance", latest.importance.toString())
            scope.setExtra("exit.pss_mb", pssMb.toString())
            scope.setExtra("exit.rss_mb", rssMb.toString())
            scope.setExtra("exit.description", description)
            scope.setExtra("exit.timestamp_ms", latest.timestamp.toString())
            scope.setExtra("exit.process_name", latest.processName)
        }
    }
}
