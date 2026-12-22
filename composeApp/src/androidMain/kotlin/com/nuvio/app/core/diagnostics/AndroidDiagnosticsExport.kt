package com.nuvio.app.core.diagnostics

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SHARED_ARCHIVE_LIFETIME_MS = 24L * 60L * 60L * 1000L

/** Writes the archive to the cache and opens the system share sheet; nothing leaves the device before the user picks. */
internal class AndroidDiagnosticsExporter(
    private val context: Context,
    private val log: DiagnosticsFileLog,
) : DiagnosticsExporter {
    override val opensShareSheet: Boolean = true

    /** The receiver is picked in the share sheet, so only the file name is decided here. */
    override fun chooseTarget(dialogTitle: String): String =
        "boatflix-diagnostics-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.zip"

    override suspend fun export(target: String): String {
        val file = withContext(Dispatchers.IO) {
            writeAndroidDiagnosticsZip(
                directory = File(context.cacheDir, "diagnostics"),
                fileName = target,
                info = androidDiagnosticsInfo(context),
                log = log,
            )
        }
        withContext(Dispatchers.Main.immediate) { share(file) }
        return file.path
    }

    private fun share(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The chooser takes the read grant from the clip data.
        send.clipData = ClipData.newRawUri(file.name, uri)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Zips [info] as `info.txt` and the log files, which were redacted when written, under `logs/`. */
internal fun writeAndroidDiagnosticsZip(
    directory: File,
    fileName: String,
    info: List<Pair<String, String>>,
    log: DiagnosticsFileLog,
): File {
    directory.mkdirs()
    // An app that received a recent archive may still be reading it.
    val expired = System.currentTimeMillis() - SHARED_ARCHIVE_LIFETIME_MS
    directory.listFiles().orEmpty().filter { it.lastModified() < expired }.forEach { it.delete() }
    val file = File(directory, fileName)
    try {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("info.txt"))
            zip.write(info.joinToString("") { (key, value) -> "$key: $value\n" }.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            log.copyTo(zip)
        }
    } catch (error: Throwable) {
        file.delete()
        throw error
    }
    return file
}
