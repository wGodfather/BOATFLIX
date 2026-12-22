package com.nuvio.app.features.settings.backup

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import co.touchlab.kermit.Logger
import java.io.ByteArrayOutputStream

internal actual val isSettingsBackupSupported: Boolean = true

private const val BACKUP_MIME_TYPE = "application/json"

private val log = Logger.withTag("SettingsBackup")

/** Holds the content and callback of the dialog that is open, across the activity result round trip. */
private class PendingBackupRequest {
    var content: String? = null
    var onResult: ((SettingsBackupFileResult) -> Unit)? = null

    fun take(): Pair<String?, ((SettingsBackupFileResult) -> Unit)?> {
        val taken = content to onResult
        content = null
        onResult = null
        return taken
    }
}

/**
 * Storage Access Framework: ACTION_CREATE_DOCUMENT to save, ACTION_OPEN_DOCUMENT to read.
 * If the activity is recreated while a picker is open the callback is lost and nothing happens.
 */
@Composable
internal actual fun rememberSettingsBackupFileAccess(): SettingsBackupFileAccess {
    val context = LocalContext.current.applicationContext
    val pendingSave = remember { PendingBackupRequest() }
    val pendingOpen = remember { PendingBackupRequest() }

    val createLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE),
    ) { uri ->
        val (content, onResult) = pendingSave.take()
        if (onResult == null) return@rememberLauncherForActivityResult
        if (uri == null || content == null) {
            onResult(SettingsBackupFileResult.Cancelled)
        } else {
            onResult(writeBackup(context, uri, content))
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val (_, onResult) = pendingOpen.take()
        if (onResult == null) return@rememberLauncherForActivityResult
        if (uri == null) {
            onResult(SettingsBackupFileResult.Cancelled)
        } else {
            onResult(readBackup(context, uri))
        }
    }

    return remember(createLauncher, openLauncher) {
        object : SettingsBackupFileAccess {
            override fun save(
                suggestedFileName: String,
                content: String,
                onResult: (SettingsBackupFileResult) -> Unit,
            ) {
                pendingSave.content = content
                pendingSave.onResult = onResult
                try {
                    createLauncher.launch(suggestedFileName)
                } catch (error: Throwable) {
                    log.e(error) { "Could not open the save dialog" }
                    pendingSave.take()
                    onResult(SettingsBackupFileResult.Failed)
                }
            }

            override fun open(onResult: (SettingsBackupFileResult) -> Unit) {
                pendingOpen.onResult = onResult
                try {
                    // Some providers report JSON as text/plain or octet-stream.
                    openLauncher.launch(arrayOf(BACKUP_MIME_TYPE, "text/plain", "application/octet-stream"))
                } catch (error: Throwable) {
                    log.e(error) { "Could not open the file picker" }
                    pendingOpen.take()
                    onResult(SettingsBackupFileResult.Failed)
                }
            }
        }
    }
}

private fun writeBackup(context: Context, uri: Uri, content: String): SettingsBackupFileResult =
    runCatching {
        val stream = checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "No output stream" }
        stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
        SettingsBackupFileResult.Done(null)
    }.getOrElse { error ->
        log.e(error) { "Could not write settings backup" }
        SettingsBackupFileResult.Failed
    }

private fun readBackup(context: Context, uri: Uri): SettingsBackupFileResult =
    runCatching {
        val stream = checkNotNull(context.contentResolver.openInputStream(uri)) { "No input stream" }
        val bytes = stream.use { input ->
            val content = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                check(content.size() + read <= SETTINGS_BACKUP_MAX_BYTES) { "Backup file too large" }
                content.write(buffer, 0, read)
            }
            content.toByteArray()
        }
        SettingsBackupFileResult.Done(bytes.toString(Charsets.UTF_8))
    }.getOrElse { error ->
        log.e(error) { "Could not read settings backup" }
        SettingsBackupFileResult.Failed
    }
