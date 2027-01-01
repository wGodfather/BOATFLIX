package com.nuvio.app.features.player

import java.awt.Desktop
import java.io.File
import java.net.URI

private data class DesktopExternalPlayerIntent(
    val request: ExternalPlayerPlaybackRequest,
    val playerId: String?,
)

internal actual object ExternalPlayerPlatform {
    private const val systemPlayerId = "system"

    /** Whether a video player was found. Without one a stream address would only open the browser, which downloads it. */
    val hasInstalledPlayer: Boolean by lazy { installedPlayers().isNotEmpty() }

    actual fun defaultPlayerId(): String? = systemPlayerId

    actual fun availablePlayers(): List<ExternalPlayerApp> =
        listOf(ExternalPlayerApp(systemPlayerId, "System default"))

    actual fun open(
        request: ExternalPlayerPlaybackRequest,
        playerId: String?,
    ): ExternalPlayerOpenResult =
        if (
            launchInstalledPlayer(request) ||
            (isSystemOpenableTarget(request.sourceUrl) && openUri(request.sourceUrl))
        ) {
            ExternalPlayerOpenResult.Opened
        } else {
            ExternalPlayerOpenResult.Failed
        }

    actual fun buildIntent(
        request: ExternalPlayerPlaybackRequest,
        playerId: String?,
    ): ExternalPlayerIntentResult =
        ExternalPlayerIntentResult.Success(DesktopExternalPlayerIntent(request, playerId))

    internal fun launch(intent: Any): Boolean {
        val desktopIntent = intent as? DesktopExternalPlayerIntent ?: return false
        return open(desktopIntent.request, desktopIntent.playerId) == ExternalPlayerOpenResult.Opened
    }

    // Starts the first installed video player with the stream as one argument. When no player is
    // found (or none starts) the caller falls back to the system URL handler as before.
    private fun launchInstalledPlayer(request: ExternalPlayerPlaybackRequest): Boolean {
        for (player in installedPlayers()) {
            val args = buildDesktopPlayerArguments(
                player = player,
                sourceUrl = request.sourceUrl,
                headers = request.sourceHeaders,
                title = request.title,
                resumePositionMs = request.resumePositionMs,
            ) ?: return false
            val started = runCatching {
                ProcessBuilder(args)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            }.isSuccess
            if (started) return true
        }
        return false
    }

    private fun installedPlayers(): List<DesktopPlayerExecutable> {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        val pathEntries = System.getenv("PATH").orEmpty().split(File.pathSeparatorChar)
        return detectDesktopPlayers(
            isWindows = osName.contains("win"),
            isMac = osName.contains("mac"),
            env = System.getenv(),
            pathEntries = pathEntries,
            fileExists = { runCatching { File(it).isFile }.getOrDefault(false) },
        )
    }

    private fun openUri(rawUri: String): Boolean {
        val uri = runCatching { URI(rawUri) }.getOrNull() ?: return false
        val desktop = runCatching { Desktop.getDesktop() }.getOrNull()

        if (desktop != null && Desktop.isDesktopSupported()) {
            val opened = runCatching {
                if (uri.scheme.equals("file", ignoreCase = true)) {
                    desktop.open(File(uri))
                } else {
                    desktop.browse(uri)
                }
            }.isSuccess
            if (opened) return true
        }

        return openWithPlatformCommand(rawUri)
    }

    private fun openWithPlatformCommand(rawUri: String): Boolean {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        val command = when {
            osName.contains("mac") -> listOf("open", rawUri)
            osName.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", rawUri)
            else -> listOf("xdg-open", rawUri)
        }
        return runCatching { ProcessBuilder(command).start() }.isSuccess
    }
}
