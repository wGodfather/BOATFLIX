package com.nuvio.app.core.diagnostics

import com.nuvio.app.core.storage.DesktopStorage
import java.time.Instant

/** Appends timestamped lines to `logs/<name>` under the application data directory; a file is emptied once it exceeds 5 MB. */
internal object DesktopDiagnosticsLog {
    private val lock = Any()

    fun append(name: String, line: String) {
        runCatching {
            synchronized(lock) {
                val file = DesktopStorage.rootDir.resolve("logs/$name").toFile()
                file.parentFile.mkdirs()
                if (file.length() > MAX_BYTES) file.writeText("")
                file.appendText("${Instant.now()} ${line.replace('\r', ' ').replace('\n', ' ')}\n")
            }
        }
    }

    private const val MAX_BYTES = 5L * 1024 * 1024
}
