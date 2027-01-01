package com.nuvio.app.core.diagnostics

import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.Logger
import co.touchlab.kermit.Severity

internal const val APP_LOG_FILE_NAME = "app.log"
private const val MAX_STACK_FRAMES = 5
private const val MAX_CAUSE_DEPTH = 10
private const val MAX_LINE_CHARS = 4000

/** Installs the `app.log` writer, the crash line and the diagnostics exporter; call once at desktop start-up. */
internal object DesktopDiagnostics {
    private var installed = false

    @Synchronized
    fun install() {
        if (installed) return
        installed = true
        runCatching { Logger.addLogWriter(DesktopAppLogWriter()) }
        runCatching {
            Thread.setDefaultUncaughtExceptionHandler(
                DesktopCrashLogHandler(Thread.getDefaultUncaughtExceptionHandler()),
            )
        }
        DiagnosticsExport.install(DesktopDiagnosticsExporter)
        PlaybackCheck.install(DesktopPlaybackCheckProbe)
    }
}

/** Writes an uncaught exception to `app.log`, then leaves it to [previous], or to stderr as the JVM does without one. */
internal class DesktopCrashLogHandler(
    private val previous: Thread.UncaughtExceptionHandler?,
    private val homeDir: String? = System.getProperty("user.home"),
    private val sink: (String) -> Unit = { DesktopDiagnosticsLog.append(APP_LOG_FILE_NAME, it) },
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            sink(redactLogLine(formatCrashLogLine(thread.name, error), homeDir))
        } catch (ignored: Throwable) {
            // The original exception matters more than failing to record it.
        }
        if (previous != null) {
            previous.uncaughtException(thread, error)
        } else {
            System.err.print("Exception in thread \"${thread.name}\" ")
            error.printStackTrace()
        }
    }
}

/**
 * Appends Warn, Error and Assert messages to `app.log`, one redacted line each. Info is left out: it
 * is mostly sync and library bookkeeping that names profiles, addon URLs and watched titles.
 * Never throws into the caller and drops anything logged while it is writing (no recursion).
 */
internal class DesktopAppLogWriter(
    private val homeDir: String? = System.getProperty("user.home"),
    private val sink: (String) -> Unit = { DesktopDiagnosticsLog.append(APP_LOG_FILE_NAME, it) },
) : LogWriter() {
    private val writing = ThreadLocal<Boolean>()

    override fun isLoggable(tag: String, severity: Severity): Boolean = severity >= Severity.Warn

    override fun log(severity: Severity, message: String, tag: String, throwable: Throwable?) {
        if (severity < Severity.Warn || writing.get() == true) return
        writing.set(true)
        try {
            sink(formatAppLogLine(severity, tag, message, throwable, homeDir))
        } catch (ignored: Throwable) {
            // A diagnostics log must never break the code that logs.
        } finally {
            writing.set(false)
        }
    }
}

/**
 * `LEVEL tag: message | ExceptionClass: message | at frame | ... | caused by RootClass: message`,
 * redacted with [redactLogLine] and capped in length. Only the top [MAX_STACK_FRAMES] frames are kept.
 */
internal fun formatAppLogLine(
    severity: Severity,
    tag: String,
    message: String,
    throwable: Throwable?,
    homeDir: String?,
): String {
    val parts = mutableListOf("${severity.name.uppercase()} ${tag.ifBlank { "-" }}: $message")
    if (throwable != null) {
        parts += describeThrowable(throwable)
        throwable.stackTrace.take(MAX_STACK_FRAMES).forEach { frame -> parts += "at $frame" }
        rootCause(throwable)?.let { cause -> parts += "caused by ${describeThrowable(cause)}" }
    }
    return redactLogLine(parts.joinToString(" | "), homeDir).take(MAX_LINE_CHARS)
}

private fun describeThrowable(error: Throwable): String =
    error.javaClass.name + (error.message?.let { ": $it" } ?: "")

private fun rootCause(error: Throwable): Throwable? {
    var current = error
    repeat(MAX_CAUSE_DEPTH) {
        val next = current.cause ?: return current.takeIf { it !== error }
        if (next === current) return current.takeIf { it !== error }
        current = next
    }
    return current.takeIf { it !== error }
}
