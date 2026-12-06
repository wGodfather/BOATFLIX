package com.nuvio.app.features.settings.backup

import androidx.compose.runtime.Composable

internal actual val isSettingsBackupSupported: Boolean = false

private object UnsupportedSettingsBackupFileAccess : SettingsBackupFileAccess {
    override fun save(suggestedFileName: String, content: String, onResult: (SettingsBackupFileResult) -> Unit) {
        onResult(SettingsBackupFileResult.Failed)
    }

    override fun open(onResult: (SettingsBackupFileResult) -> Unit) {
        onResult(SettingsBackupFileResult.Failed)
    }
}

@Composable
internal actual fun rememberSettingsBackupFileAccess(): SettingsBackupFileAccess = UnsupportedSettingsBackupFileAccess
