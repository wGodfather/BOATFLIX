package com.nuvio.app.features.settings.backup

import androidx.compose.runtime.Composable
import co.touchlab.kermit.Logger
import java.awt.KeyboardFocusManager
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

internal actual val isSettingsBackupSupported: Boolean = true

/**
 * Uses a Swing JFileChooser like the download folder picker. The dialog blocks until it
 * closes and pumps its own events, so it is called straight from the click handler.
 */
private object DesktopSettingsBackupFileAccess : SettingsBackupFileAccess {
    private val log = Logger.withTag("SettingsBackup")

    private fun chooser(): JFileChooser = JFileChooser(File(System.getProperty("user.home"))).apply {
        fileSelectionMode = JFileChooser.FILES_ONLY
        isMultiSelectionEnabled = false
        fileFilter = FileNameExtensionFilter("JSON", "json")
    }

    private fun parentWindow() = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow

    override fun save(suggestedFileName: String, content: String, onResult: (SettingsBackupFileResult) -> Unit) {
        val chooser = chooser()
        chooser.selectedFile = File(chooser.currentDirectory, suggestedFileName)
        if (chooser.showSaveDialog(parentWindow()) != JFileChooser.APPROVE_OPTION) {
            onResult(SettingsBackupFileResult.Cancelled)
            return
        }
        val picked = chooser.selectedFile ?: return onResult(SettingsBackupFileResult.Cancelled)
        val target = if (picked.name.endsWith(".json", ignoreCase = true)) {
            picked
        } else {
            File(picked.parentFile, "${picked.name}.json")
        }
        val result = runCatching { target.writeText(content, Charsets.UTF_8) }
        result.exceptionOrNull()?.let { log.e(it) { "Could not write settings backup" } }
        onResult(if (result.isSuccess) SettingsBackupFileResult.Done(null) else SettingsBackupFileResult.Failed)
    }

    override fun open(onResult: (SettingsBackupFileResult) -> Unit) {
        val chooser = chooser()
        if (chooser.showOpenDialog(parentWindow()) != JFileChooser.APPROVE_OPTION) {
            onResult(SettingsBackupFileResult.Cancelled)
            return
        }
        val file = chooser.selectedFile ?: return onResult(SettingsBackupFileResult.Cancelled)
        val text = runCatching {
            if (file.length() > SETTINGS_BACKUP_MAX_BYTES) null else file.readText(Charsets.UTF_8)
        }.onFailure { log.e(it) { "Could not read settings backup" } }.getOrNull()
        onResult(if (text != null) SettingsBackupFileResult.Done(text) else SettingsBackupFileResult.Failed)
    }
}

@Composable
internal actual fun rememberSettingsBackupFileAccess(): SettingsBackupFileAccess = DesktopSettingsBackupFileAccess
