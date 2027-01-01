package com.nuvio.app.core.diagnostics

import com.nuvio.app.core.storage.DesktopStorage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/**
 * Appends timestamped lines to `logs/<name>` under the application data directory; once a file
 * exceeds 5 MB it is renamed to `<name>.1` (replacing the previous one) and a new file is started.
 */
internal object DesktopDiagnosticsLog {
    private val lock = Any()

    fun append(name: String, line: String) {
        runCatching { append(DesktopStorage.rootDir.resolve("logs").toFile(), name, line) }
    }

    internal fun append(directory: File, name: String, line: String, maxBytes: Long = MAX_BYTES) {
        synchronized(lock) {
            val file = File(directory, name)
            directory.mkdirs()
            if (file.length() > maxBytes) {
                runCatching {
                    Files.move(file.toPath(), File(directory, "$name.1").toPath(), StandardCopyOption.REPLACE_EXISTING)
                }.onFailure {
                    // Windows: another process holds the file open without delete sharing; empty it as before.
                    file.writeText("")
                }
            }
            file.appendText("${Instant.now()} ${line.replace('\r', ' ').replace('\n', ' ')}\n")
        }
    }

    internal fun sizeBytes(directory: File): Long = logFiles(directory).sumOf { it.length() }

    /** Deletes the logs in [directory]; false when a file kept its lines. New lines start new files. */
    internal fun clear(directory: File): Boolean = synchronized(lock) {
        logFiles(directory).map { file ->
            // Windows: a file another process holds open cannot be deleted, but it can be emptied.
            file.delete() || runCatching { file.writeText("") }.isSuccess
        }.all { it }
    }

    /** Only files this object writes: `<name>.log` and `<name>.log.1` directly in [directory], never links. */
    private fun logFiles(directory: File): List<File> = directory.listFiles().orEmpty().filter { file ->
        LOG_FILE_NAME.matches(file.name) && file.isFile && !Files.isSymbolicLink(file.toPath())
    }

    private val LOG_FILE_NAME = Regex("""[\w-]+\.log(\.1)?""")
    private const val MAX_BYTES = 5L * 1024 * 1024
}
