package com.nuvio.app.features.player

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.isDesktop
import com.nuvio.app.isIos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

internal const val EXTERNAL_TORRENT_START_TIMEOUT_MS = 60_000L

/**
 * Whether the torrent engine can keep serving while another app plays. iOS suspends this app, and the engine with
 * it, as soon as the other one is in front.
 */
internal val torrentServesOtherApps: Boolean
    get() = (AppFeaturePolicy.externalPlayerSupported || isDesktop) && !isIos

internal fun opensTorrentExternally(
    servesOtherApps: Boolean,
    forceExternal: Boolean,
    forceInternal: Boolean,
    externalPlayerEnabled: Boolean,
): Boolean = servesOtherApps && !forceInternal && (forceExternal || externalPlayerEnabled)

/**
 * The URL another app can play. For a torrent [activeSourceUrl] is only a placeholder; the engine's
 * [resolvedTorrentUrl] is the real one, null until the torrent is ready.
 */
internal fun externalPlayerSourceUrl(
    activeSourceUrl: String,
    isTorrent: Boolean,
    resolvedTorrentUrl: String?,
    servesOtherApps: Boolean,
): String? = when {
    !isTorrent -> activeSourceUrl
    servesOtherApps -> resolvedTorrentUrl
    else -> null
}

internal sealed interface ExternalTorrentStart {
    data class Ready(val url: String) : ExternalTorrentStart
    data class Failed(val error: Exception) : ExternalTorrentStart
    data object TimedOut : ExternalTorrentStart
}

internal suspend fun startTorrentForExternalPlayer(start: suspend () -> String): ExternalTorrentStart = try {
    withTimeoutOrNull(EXTERNAL_TORRENT_START_TIMEOUT_MS) { start() }
        ?.let { ExternalTorrentStart.Ready(it) }
        ?: ExternalTorrentStart.TimedOut
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    ExternalTorrentStart.Failed(error)
}

/**
 * A torrent served to an external player. It is [release]d once: when the user comes back from that player, when
 * the player could not be opened, or when the screen that started it goes away.
 */
internal class ExternalTorrentSession(private val release: () -> Unit) {
    private var active = false
    private var playerOpened = false
    private var appLeft = false

    fun begin() {
        active = true
        playerOpened = false
        appLeft = false
    }

    /** Without [appInFront] the user has already left, so the next return ends the session. */
    fun onPlayerOpened(appInFront: Boolean) {
        playerOpened = active
        appLeft = active && !appInFront
    }

    fun onAppPaused() {
        appLeft = playerOpened
    }

    fun onAppResumed() {
        if (appLeft) end()
    }

    fun end() {
        if (!active) return
        active = false
        playerOpened = false
        appLeft = false
        release()
    }
}

/** Keeps the app's process running while it serves a torrent to another app. Only Android needs it. */
internal expect fun startExternalTorrentKeepAlive(title: String, text: String)

internal expect fun stopExternalTorrentKeepAlive()
