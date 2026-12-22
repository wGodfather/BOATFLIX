package com.nuvio.app.core.diagnostics

private const val MAX_CRASH_FRAMES = 40
private const val MAX_CRASH_CHARS = 16_000

/**
 * One line for an uncaught exception: `CRASH thread=<name>: Class: message | at frame | ... | Caused by: ...`.
 * Not redacted: the caller passes it through its platform's redaction.
 */
internal fun formatCrashLogLine(threadName: String, error: Throwable): String =
    "CRASH thread=$threadName: ${throwableLogText(error, MAX_CRASH_FRAMES)}".take(MAX_CRASH_CHARS)

/** The stack trace on one line, with at most [maxFrames] frames for the exception and for each of its causes. */
internal fun throwableLogText(error: Throwable, maxFrames: Int): String {
    var frames = 0
    return error.stackTraceToString().lineSequence()
        .map { it.trim() }
        .filter { line ->
            val isFrame = line.startsWith("at ")
            frames = if (isFrame) frames + 1 else 0
            line.isNotEmpty() && (!isFrame || frames <= maxFrames)
        }
        .joinToString(" | ")
}
