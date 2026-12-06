package com.nuvio.app.features.player

import java.io.File
import java.net.URI

internal enum class DesktopPlayerKind { Vlc, Mpv, Other }

internal data class DesktopPlayerExecutable(
    val kind: DesktopPlayerKind,
    val name: String,
    val path: String,
)

/**
 * Finds installed external players in preference order (VLC, mpv, MPC-HC, MPC-BE, PotPlayer).
 * Pure: environment, PATH entries and file existence are passed in.
 */
internal fun detectDesktopPlayers(
    isWindows: Boolean,
    isMac: Boolean,
    env: Map<String, String>,
    pathEntries: List<String>,
    fileExists: (String) -> Boolean,
): List<DesktopPlayerExecutable> {
    val sep = if (isWindows) "\\" else "/"
    fun join(dir: String, name: String): String = dir.trimEnd('/', '\\') + sep + name

    fun onPath(fileName: String): String? =
        pathEntries
            .map { it.trim().trim('"') }
            .filter { it.isNotEmpty() }
            .map { join(it, fileName) }
            .firstOrNull(fileExists)

    val found = mutableListOf<DesktopPlayerExecutable>()
    fun add(kind: DesktopPlayerKind, name: String, candidates: List<String>) {
        val hit = candidates.firstOrNull(fileExists) ?: return
        found += DesktopPlayerExecutable(kind, name, hit)
    }

    if (isWindows) {
        val programDirs = listOf("ProgramFiles", "ProgramW6432", "ProgramFiles(x86)")
            .mapNotNull { env[it]?.trim()?.takeIf { dir -> dir.isNotEmpty() } }
            .distinct()
        fun inProgramDirs(relative: String) = programDirs.map { join(it, relative) }

        add(DesktopPlayerKind.Vlc, "VLC", inProgramDirs("VideoLAN\\VLC\\vlc.exe"))

        val home = env["USERPROFILE"]?.trim().orEmpty()
        val choco = env["ChocolateyInstall"]?.trim().orEmpty()
        val mpvCandidates = buildList {
            onPath("mpv.exe")?.let { add(it) }
            if (home.isNotEmpty()) {
                add(join(home, "scoop\\apps\\mpv\\current\\mpv.exe"))
                add(join(home, "scoop\\shims\\mpv.exe"))
            }
            if (choco.isNotEmpty()) add(join(choco, "bin\\mpv.exe"))
        }
        add(DesktopPlayerKind.Mpv, "mpv", mpvCandidates)

        add(DesktopPlayerKind.Other, "MPC-HC", inProgramDirs("MPC-HC\\mpc-hc64.exe"))
        add(DesktopPlayerKind.Other, "MPC-BE", inProgramDirs("MPC-BE x64\\mpc-be64.exe"))
        add(DesktopPlayerKind.Other, "PotPlayer", inProgramDirs("DAUM\\PotPlayer\\PotPlayerMini64.exe"))
    } else {
        val vlc = buildList {
            onPath("vlc")?.let { add(it) }
            if (isMac) add("/Applications/VLC.app/Contents/MacOS/VLC")
        }
        add(DesktopPlayerKind.Vlc, "VLC", vlc)
        val mpv = buildList {
            onPath("mpv")?.let { add(it) }
            if (isMac) add("/Applications/mpv.app/Contents/MacOS/mpv")
        }
        add(DesktopPlayerKind.Mpv, "mpv", mpv)
    }
    return found
}

/**
 * Accepts http(s) URLs and file: URIs only; returns the single argument to hand to the player,
 * or null when the source must not be launched.
 */
internal fun desktopPlayerTarget(sourceUrl: String): String? {
    val uri = runCatching { URI(sourceUrl.trim()) }.getOrNull() ?: return null
    return when (uri.scheme?.lowercase()) {
        "http", "https" -> if (uri.host.isNullOrBlank()) null else uri.toString()
        "file" -> runCatching { File(uri).path }.getOrNull()?.takeIf { it.isNotBlank() }
        else -> null
    }
}

private val systemOpenableFileExtensions = setOf(
    "mkv", "mp4", "m4v", "avi", "mov", "webm", "ts", "m2ts", "mpg", "mpeg", "wmv", "flv", "m3u8",
    "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav",
)

/**
 * Whether the source may go to the system handler when no player was found: an http(s) URL, a magnet
 * link, or a local media file. The system handler would run anything else: an executable, or another
 * protocol handler.
 */
internal fun isSystemOpenableTarget(sourceUrl: String): Boolean {
    val trimmed = sourceUrl.trim()
    if (trimmed.startsWith("magnet:", ignoreCase = true)) return true
    val target = desktopPlayerTarget(trimmed) ?: return false
    if (!trimmed.startsWith("file", ignoreCase = true)) return true
    return target.substringAfterLast('.', "").lowercase() in systemOpenableFileExtensions
}

// Headers and titles come from third-party addons. A quote or a backslash could break out of the
// argument when Windows rebuilds the command line, and a comma splits mpv's header list.
private fun isSafeArgumentText(value: String): Boolean =
    value.none { it == '"' || it == '\\' || it < ' ' || it == '\u007f' }

private val safeHeaderName = Regex("^[A-Za-z0-9-]+$")

private fun isSafeHeader(name: String, value: String): Boolean =
    safeHeaderName.matches(name) &&
        value.all { it in ' '..'~' } && ',' !in value && isSafeArgumentText(value)

/** Builds the full argument list (executable first). Returns null if the source is not launchable. */
internal fun buildDesktopPlayerArguments(
    player: DesktopPlayerExecutable,
    sourceUrl: String,
    headers: Map<String, String> = emptyMap(),
    title: String? = null,
    resumePositionMs: Long = 0L,
): List<String>? {
    val target = desktopPlayerTarget(sourceUrl) ?: return null
    val isRemote = !sourceUrl.trim().startsWith("file", ignoreCase = true)
    val safeHeaders = if (isRemote) headers.filter { (k, v) -> isSafeHeader(k, v) } else emptyMap()
    fun header(name: String): String? =
        safeHeaders.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    val startSeconds = resumePositionMs / 1000

    val args = mutableListOf(player.path)
    when (player.kind) {
        DesktopPlayerKind.Vlc -> {
            header("Referer")?.let { args += "--http-referrer=$it" }
            header("User-Agent")?.let { args += "--http-user-agent=$it" }
            if (startSeconds > 0) args += "--start-time=$startSeconds"
        }
        DesktopPlayerKind.Mpv -> {
            header("User-Agent")?.let { args += "--user-agent=$it" }
            val fields = safeHeaders
                .filterKeys { !it.equals("User-Agent", ignoreCase = true) }
                .map { (k, v) -> "$k: $v" }
            if (fields.isNotEmpty()) args += "--http-header-fields=" + fields.joinToString(",")
            title?.takeIf { it.isNotBlank() && isSafeArgumentText(it) }
                ?.let { args += "--force-media-title=$it" }
            if (startSeconds > 0) args += "--start=$startSeconds"
        }
        DesktopPlayerKind.Other -> Unit
    }
    // End of options for VLC/mpv would be "--"; mpv and VLC both accept it, but the target is
    // always an absolute URL or path, so it cannot be parsed as an option.
    args += target
    return args
}
