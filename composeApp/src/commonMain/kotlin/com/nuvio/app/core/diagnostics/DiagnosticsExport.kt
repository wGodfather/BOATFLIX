package com.nuvio.app.core.diagnostics

/** Saves the app's diagnostics logs to a file the user picks. */
internal interface DiagnosticsExporter {
    /** True when [export] hands the archive to the system share sheet, where the user picks the receiver. */
    val opensShareSheet: Boolean
        get() = false

    /** Asks where to save the archive and blocks until the dialog closes; null when cancelled. Call on the UI thread. */
    fun chooseTarget(dialogTitle: String): String?

    /** Writes the archive to [target] and returns the saved file's absolute path; throws on failure. */
    suspend fun export(target: String): String

    /** Size of the log files on this device. */
    suspend fun logSizeBytes(): Long

    /** Deletes the log files and nothing else; false when one of them is still there with its lines. */
    suspend fun clearLogs(): Boolean
}

/** The desktop and Android apps install an exporter at start-up; elsewhere the settings row stays hidden. */
internal object DiagnosticsExport {
    var exporter: DiagnosticsExporter? = null
        private set

    val isSupported: Boolean
        get() = exporter != null

    fun install(exporter: DiagnosticsExporter) {
        this.exporter = exporter
    }
}
