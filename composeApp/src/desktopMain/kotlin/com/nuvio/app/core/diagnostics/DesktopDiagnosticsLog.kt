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

    private const val MAX_BYTES = 5L * 1024 * 1024
}
