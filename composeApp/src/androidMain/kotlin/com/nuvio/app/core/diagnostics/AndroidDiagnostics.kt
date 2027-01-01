package com.nuvio.app.core.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity
import java.io.File
import java.util.Locale

private const val MAX_STACK_FRAMES = 5
private const val MAX_LINE_CHARS = 4000

/** Installs the app's own log file, the crash line and the diagnostics exporter; called once from the Application. */
internal object AndroidDiagnostics {
    @Volatile
    private var fileLog: DiagnosticsFileLog? = null

    @Synchronized
    fun install(context: Context) {
        if (fileLog != null) return
        try {
            val log = DiagnosticsFileLog(File(context.filesDir, "logs"))
            fileLog = log
            log.append { "START " + androidDiagnosticsInfo(context).joinToString(" ") { (key, value) -> "$key=$value" } }
            Logger.addLogWriter(AndroidFileLogWriter(log))
            // Before Sentry starts: Sentry then calls this handler, and this one Android's, which ends the process.
            Thread.setDefaultUncaughtExceptionHandler(
                AndroidCrashLogHandler(log, Thread.getDefaultUncaughtExceptionHandler()),
            )
            DiagnosticsExport.install(AndroidDiagnosticsExporter(context, log))
            PlaybackCheck.install(AndroidPlaybackCheckProbe(context))
        } catch (error: Throwable) {
            Log.w("AndroidDiagnostics", "Could not start the diagnostics log", error)
        }
    }

    fun append(severity: Severity, tag: String, message: String, error: Throwable?) {
        fileLog?.append { formatAndroidLogLine(severity, tag, message, error) }
    }
}

/** The same calls as [Log], for lines that must also reach the exported log file. */
internal object DiagLog {
    fun i(tag: String, message: String) {
        Log.i(tag, message)
        AndroidDiagnostics.append(Severity.Info, tag, message, null)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        Log.w(tag, message, error)
        AndroidDiagnostics.append(Severity.Warn, tag, message, error)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, message, error)
        AndroidDiagnostics.append(Severity.Error, tag, message, error)
    }
}

/** Warnings and errors only: as on desktop, Info names profiles, addon URLs and watched titles. */
internal class AndroidFileLogWriter(private val log: DiagnosticsFileLog) : LogWriter() {
    override fun isLoggable(tag: String, severity: Severity): Boolean = severity >= Severity.Warn

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        if (severity >= Severity.Warn) log.append { formatAndroidLogLine(severity, tag, message, throwable) }
    }
}

/** Records the crash before [previous] runs, because Android's own handler ends the process. */
internal class AndroidCrashLogHandler(
    private val log: DiagnosticsFileLog,
    private val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            log.appendNow { formatCrashLogLine(thread.name, error) }
        } catch (ignored: Throwable) {
            // The original exception matters more than failing to record it.
        } finally {
            previous?.uncaughtException(thread, error)
        }
    }
}

internal fun formatAndroidLogLine(severity: Severity, tag: String, message: String, error: Throwable?): String {
    val text = "${severity.name.uppercase(Locale.ROOT)} ${tag.ifBlank { "-" }}: $message"
    return (if (error == null) text else "$text | ${throwableLogText(error, MAX_STACK_FRAMES)}").take(MAX_LINE_CHARS)
}

/** App version, device and memory only: no settings values, accounts, URLs or device identifiers. */
internal fun androidDiagnosticsInfo(context: Context): List<Pair<String, String>> {
    fun value(read: () -> Any?): String = runCatching { read()?.toString() }.getOrNull() ?: "unknown"
    val memory = runCatching {
        ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
    }.getOrNull()
    return listOf(
        "app.version" to value {
            context.packageManager.getPackageInfo(context.packageName, 0).let { info ->
                @Suppress("DEPRECATION")
                "${info.versionName}(${info.versionCode})"
            }
        },
        "device" to value { "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})" },
        "hardware" to value { Build.HARDWARE },
        "android" to value { "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" },
        "abis" to value { Build.SUPPORTED_ABIS.joinToString(",") },
        "tv" to value {
            (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
                Configuration.UI_MODE_TYPE_TELEVISION
        },
        "ram.total.mb" to value { memory?.let { it.totalMem / (1024 * 1024) } },
        "ram.available.mb" to value { memory?.let { it.availMem / (1024 * 1024) } },
        "heap.max.mb" to value { Runtime.getRuntime().maxMemory() / (1024 * 1024) },
        "locale" to value { Locale.getDefault().toLanguageTag() },
    )
}
