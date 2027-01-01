package com.nuvio.app.core.diagnostics

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private const val MAX_FILE_BYTES = 1024L * 1024L
private const val MAX_PENDING_LINES = 500
private const val FLUSH_WAIT_MS = 500L

/**
 * `app.log` and one previous generation `app.log.1` in [directory], each at most [maxBytes]. Lines are built,
 * redacted and written on one low-priority thread; when the disk cannot keep up new lines are dropped instead
 * of piling up. Nothing here throws into the code that logs.
 */
internal class DiagnosticsFileLog(
    private val directory: File,
    private val maxBytes: Long = MAX_FILE_BYTES,
) {
    private val current = File(directory, "app.log")
    private val previous = File(directory, "app.log.1")
    private val fileLock = Any()
    private val timestamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val writer = ThreadPoolExecutor(
        1,
        1,
        10L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(MAX_PENDING_LINES),
        { task ->
            Thread(task, "boatflix-log").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }
        },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }

    /** Queues a line; [line] runs on the log thread. */
    fun append(line: () -> String) {
        val now = System.currentTimeMillis()
        try {
            writer.execute { write(now, line) }
        } catch (ignored: Throwable) {
            // For example no memory left for the thread.
        }
    }

    /** Writes on the calling thread, after everything still queued: the process is about to die. */
    fun appendNow(line: () -> String) {
        flush()
        write(System.currentTimeMillis(), line)
    }

    /** Adds both generations to [zip] under `logs/`, oldest first. */
    fun copyTo(zip: ZipOutputStream) {
        flush()
        synchronized(fileLock) {
            listOf(previous, current).filter { it.isFile }.forEach { file ->
                zip.putNextEntry(ZipEntry("logs/${file.name}"))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun sizeBytes(): Long = synchronized(fileLock) { current.length() + previous.length() }

    /** Deletes both generations, including lines still queued; false when a file could not be deleted. */
    fun clear(): Boolean {
        flush()
        return synchronized(fileLock) {
            current.delete()
            previous.delete()
            !current.exists() && !previous.exists()
        }
    }

    private fun flush() {
        try {
            while (true) {
                (writer.queue.poll() ?: break).run()
            }
            // The log thread may still be busy with the one line it had already taken.
            writer.submit {}.get(FLUSH_WAIT_MS, TimeUnit.MILLISECONDS)
        } catch (ignored: Throwable) {
            // A missing last line is better than a blocked caller.
        }
    }

    private fun write(timeMs: Long, line: () -> String) {
        try {
            val text = redactAndroidLogLine(line().replace('\r', ' ').replace('\n', ' '))
            synchronized(fileLock) {
                val bytes = "${timestamp.format(Date(timeMs))} $text\n".toByteArray(Charsets.UTF_8)
                directory.mkdirs()
                if (current.length() > 0L && current.length() + bytes.size > maxBytes) {
                    previous.delete()
                    // A file that cannot be renamed is emptied, so the size limit always holds.
                    if (!current.renameTo(previous)) current.delete()
                }
                current.appendBytes(bytes)
            }
        } catch (ignored: Throwable) {
            // Full or unreadable storage must not affect the app.
        }
    }
}
