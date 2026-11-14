package com.nuvio.app

import com.nuvio.app.features.player.desktop.DesktopHostOs
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// Compose Desktop's density carries the display scale but not the Windows
// "Text size" accessibility setting (Settings > Accessibility > Text size), which
// Windows stores as a percentage in HKCU\Software\Microsoft\Accessibility\TextScaleFactor.
// It is read once at launch, off the UI thread; a change applies on the next start.
internal object WindowsTextScale {
    private val mutableScale = MutableStateFlow<Float?>(null)
    val scale: StateFlow<Float?> = mutableScale

    fun loadAsync() {
        if (DesktopHostOs.current != DesktopHostOs.WINDOWS) return
        thread(isDaemon = true, name = "windows-text-scale") {
            mutableScale.value = runCatching(::readTextScaleFactor).getOrNull()
        }
    }

    private fun readTextScaleFactor(): Float? {
        val process = ProcessBuilder(
            "reg", "query", """HKCU\Software\Microsoft\Accessibility""", "/v", "TextScaleFactor",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor(5, TimeUnit.SECONDS)
        return parseWindowsTextScaleFactor(output)
    }
}

/** Reads the TextScaleFactor DWORD from `reg query` output; Windows allows 100 to 225 percent. */
internal fun parseWindowsTextScaleFactor(regQueryOutput: String): Float? {
    val match = Regex("""TextScaleFactor\s+REG_DWORD\s+0x([0-9a-fA-F]+)""").find(regQueryOutput) ?: return null
    val percent = match.groupValues[1].toIntOrNull(16) ?: return null
    return if (percent in 100..225) percent / 100f else null
}
