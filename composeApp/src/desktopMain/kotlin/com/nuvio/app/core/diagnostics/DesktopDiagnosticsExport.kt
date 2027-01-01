package com.nuvio.app.core.diagnostics

import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.settings.DesktopRendererSettings
import java.awt.KeyboardFocusManager
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val DIAGNOSTICS_INFO_ENTRY = "info.txt"
internal const val DIAGNOSTICS_LOGS_PREFIX = "logs/"

internal object DesktopDiagnosticsExporter : DiagnosticsExporter {
    override fun chooseTarget(dialogTitle: String): String? {
        val chooser = JFileChooser().apply {
            this.dialogTitle = dialogTitle
            fileSelectionMode = JFileChooser.FILES_ONLY
            isMultiSelectionEnabled = false
            fileFilter = FileNameExtensionFilter("ZIP", "zip")
            selectedFile = File(currentDirectory, defaultDiagnosticsFileName())
        }
        val parent = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return null
        val file = chooser.selectedFile?.absoluteFile ?: return null
        return if (file.name.endsWith(".zip", ignoreCase = true)) {
            file.path
        } else {
            File(file.parentFile, "${file.name}.zip").path
        }
    }

    override suspend fun export(target: String): String = withContext(Dispatchers.IO) {
        val file = File(target).absoluteFile
        writeDiagnosticsZip(
            logsDir = DesktopStorage.rootDir.resolve("logs").toFile(),
            target = file,
            infoText = desktopDiagnosticsInfo(),
            homeDir = System.getProperty("user.home"),
        )
        file.path
    }

    override suspend fun logSizeBytes(): Long = withContext(Dispatchers.IO) {
        DesktopDiagnosticsLog.sizeBytes(DesktopStorage.rootDir.resolve("logs").toFile())
    }

    override suspend fun clearLogs(): Boolean = withContext(Dispatchers.IO) {
        DesktopDiagnosticsLog.clear(DesktopStorage.rootDir.resolve("logs").toFile())
    }
}

internal fun defaultDiagnosticsFileName(now: LocalDateTime = LocalDateTime.now()): String =
    "boatflix-diagnostics-${now.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.zip"

/**
 * Writes [target] as a zip holding [infoText] as `info.txt` and every regular file directly inside
 * [logsDir] (current and `.1` generations) under `logs/`, each line passed through [redactLogLine].
 * Subfolders, links and anything outside [logsDir] are never read. Returns the entry names.
 */
internal fun writeDiagnosticsZip(
    logsDir: File,
    target: File,
    infoText: String,
    homeDir: String?,
): List<String> {
    val targetFile = target.absoluteFile.normalize()
    val logFiles = logsDir.listFiles()
        .orEmpty()
        .filter { file ->
            file.isFile &&
                !Files.isSymbolicLink(file.toPath()) &&
                file.absoluteFile.normalize() != targetFile
        }
        .sortedBy { it.name }
    val entries = mutableListOf<String>()
    targetFile.parentFile?.mkdirs()
    try {
        ZipOutputStream(BufferedOutputStream(Files.newOutputStream(targetFile.toPath()))).use { zip ->
            val writer = OutputStreamWriter(zip, Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(DIAGNOSTICS_INFO_ENTRY))
            infoText.lineSequence().forEach { line ->
                writer.write(redactLogLine(line, homeDir))
                writer.write("\n")
            }
            writer.flush()
            zip.closeEntry()
            entries += DIAGNOSTICS_INFO_ENTRY

            logFiles.forEach { file ->
                val name = DIAGNOSTICS_LOGS_PREFIX + file.name
                zip.putNextEntry(ZipEntry(name))
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    lines.forEach { line ->
                        writer.write(redactLogLine(line, homeDir))
                        writer.write("\n")
                    }
                }
                writer.flush()
                zip.closeEntry()
                entries += name
            }
        }
    } catch (error: Throwable) {
        runCatching { Files.deleteIfExists(targetFile.toPath()) }
        throw error
    }
    return entries
}

/**
 * The torrent engine's program as it lies on the disk, relative to [binDirectory]. An antivirus program that
 * blocks it usually deletes it, so "missing" after a try to play something is the answer to "nothing starts".
 */
internal fun engineFileInfo(binDirectory: File): String =
    binDirectory.walkTopDown().filter { it.isFile }.toList()
        .joinToString("; ") { file ->
            "${file.relativeTo(binDirectory).invariantSeparatorsPath} ${file.length()} bytes " +
                Instant.ofEpochMilli(file.lastModified())
        }
        .ifEmpty { "missing" }

/** Microsoft's web view runtime, which draws the player's controls on Windows; null on other systems. */
private fun webViewRuntimeInfo(): String? {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
    return listOfNotNull(System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"), System.getenv("LOCALAPPDATA"))
        .flatMap { File(it, "Microsoft/EdgeWebView/Application").listFiles().orEmpty().toList() }
        .filter { it.isDirectory && it.name.firstOrNull()?.isDigit() == true }
        .joinToString { it.name }
        .ifEmpty { "not found" }
}

/** Versions, platform and counts only: no settings values, accounts, URLs or paths. */
internal fun desktopDiagnosticsInfo(): String = buildString {
    fun line(key: String, value: () -> Any?) {
        val text = runCatching { value()?.toString() }.getOrNull() ?: "unknown"
        append(key).append(": ").append(text).append('\n')
    }
    line("exported") { Instant.now() }
    line("app.version") { AppVersionConfig.DESKTOP_VERSION_NAME }
    line("app.build") { AppVersionConfig.DESKTOP_VERSION_CODE }
    line("os.name") { System.getProperty("os.name") }
    line("os.version") { System.getProperty("os.version") }
    line("os.arch") { System.getProperty("os.arch") }
    line("java.version") { System.getProperty("java.version") }
    line("java.vendor") { System.getProperty("java.vendor") }
    line("java.vm") { "${System.getProperty("java.vm.name")} ${System.getProperty("java.vm.version")}" }
    line("locale") { Locale.getDefault().toLanguageTag() }
    line("cpu.count") { Runtime.getRuntime().availableProcessors() }
    line("memory.max.mb") { Runtime.getRuntime().maxMemory() / (1024 * 1024) }
    line("renderer.skiko.renderApi") { System.getProperty("skiko.renderApi") ?: "default" }
    line("renderer.opengl.setting.supported") { DesktopRendererSettings.isSupported }
    line("renderer.opengl.setting.enabled") { DesktopRendererSettings.useOpenGl }
    line("addons.installed") { AddonRepository.uiState.value.addons.size }
    line("engine.file") { engineFileInfo(DesktopStorage.rootDir.resolve("torrserver/bin").toFile()) }
    line("engine.state") { P2pStreamingEngine.state.value::class.simpleName }
    line("disk.free.mb") { Files.getFileStore(DesktopStorage.rootDir).usableSpace / (1024 * 1024) }
    line("network.condition") { NetworkStatusRepository.uiState.value.condition }
    line("downloads") {
        DownloadsRepository.uiState.value.items.groupingBy { it.status }.eachCount().entries
            .joinToString { (status, count) -> "$status=$count" }.ifEmpty { "none" }
    }
    webViewRuntimeInfo()?.let { runtime -> line("webview2.runtime") { runtime } }
}
