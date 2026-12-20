package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import java.awt.KeyboardFocusManager
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/** Swing JFileChooser like the backup picker: blocks until closed, so it runs straight from the click. */
@Composable
internal actual fun rememberSubtitleFilePicker(onPicked: (PickedSubtitleFile) -> Unit): (() -> Unit)? {
    val currentOnPicked = rememberUpdatedState(onPicked)
    return {
        val chooser = JFileChooser(File(System.getProperty("user.home"))).apply {
            fileSelectionMode = JFileChooser.FILES_ONLY
            isMultiSelectionEnabled = false
            fileFilter = FileNameExtensionFilter("Subtitles (srt, ass, ssa, vtt, sub)", "srt", "ass", "ssa", "vtt", "sub")
        }
        val parent = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) {
            chooser.selectedFile?.let { file ->
                currentOnPicked.value(PickedSubtitleFile(source = file.absolutePath, displayName = file.name))
            }
        }
    }
}
