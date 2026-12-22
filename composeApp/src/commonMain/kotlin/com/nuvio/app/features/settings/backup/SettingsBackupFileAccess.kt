package com.nuvio.app.features.settings.backup

import androidx.compose.runtime.Composable

/** Largest backup file written or read; history and progress take a few hundred bytes per entry. */
internal const val SETTINGS_BACKUP_MAX_BYTES = 16 * 1024 * 1024

internal sealed interface SettingsBackupFileResult {
    /** Saved, or for open the file text. */
    data class Done(val text: String?) : SettingsBackupFileResult
    data object Cancelled : SettingsBackupFileResult
    data object Failed : SettingsBackupFileResult
}

/** Save and open dialogs for backup files. Results are delivered on the UI thread. */
internal interface SettingsBackupFileAccess {
    fun save(suggestedFileName: String, content: String, onResult: (SettingsBackupFileResult) -> Unit)

    fun open(onResult: (SettingsBackupFileResult) -> Unit)
}

/** False where the platform has no file dialogs wired up (iOS); the rows are hidden there. */
internal expect val isSettingsBackupSupported: Boolean

@Composable
internal expect fun rememberSettingsBackupFileAccess(): SettingsBackupFileAccess
