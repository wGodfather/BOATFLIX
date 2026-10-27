package com.nuvio.app.features.player

import com.nuvio.app.core.diagnostics.DesktopDiagnosticsLog
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.P2pStreamingState

/**
 * Writes `logs/playback.log`: one line when playback starts, when the player enters or leaves its
 * loading state, and every five seconds while playing. Each line carries the mpv position, how many
 * seconds are buffered ahead, and the live TorrServer figures, so a freeze can be attributed to the
 * network (buffer empty, low speed) or to decoding (buffer full, position not advancing).
 */
internal class PlaybackDiagnostics(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val p2pState: () -> P2pStreamingState = { P2pStreamingEngine.state.value },
    private val sink: (String) -> Unit = { DesktopDiagnosticsLog.append("playback.log", it) },
) {
    private var started = false
    private var wasLoading = false
    private var lastSampleAtMs = 0L
    private var lastSamplePositionMs = 0L

    fun record(snapshot: PlayerPlaybackSnapshot) {
        val now = clockMs()
        val event = when {
            !started -> "start"
            snapshot.isLoading && !wasLoading -> "stall"
            !snapshot.isLoading && wasLoading -> "resume"
            snapshot.isPlaying && now - lastSampleAtMs >= SAMPLE_INTERVAL_MS -> "sample"
            else -> null
        }
        wasLoading = snapshot.isLoading
        if (event == null) return
        val advanced = if (event == "sample") {
            " advanced=${seconds(snapshot.positionMs - lastSamplePositionMs)}/${seconds(now - lastSampleAtMs)}"
        } else ""
        sink("$event pos=${seconds(snapshot.positionMs)} ahead=${seconds(snapshot.bufferedPositionMs - snapshot.positionMs)}" +
            " loading=${snapshot.isLoading} playing=${snapshot.isPlaying} speed=${snapshot.playbackSpeed}x$advanced ${swarm(p2pState())}")
        started = true
        lastSampleAtMs = now
        lastSamplePositionMs = snapshot.positionMs
    }

    private fun swarm(state: P2pStreamingState): String = when (state) {
        is P2pStreamingState.Streaming ->
            "p2p=streaming down=${megabytes(state.downloadSpeed)}/s peers=${state.peers} seeds=${state.seeds} preloaded=${megabytes(state.deliveredBytes)}"
        is P2pStreamingState.Connecting -> "p2p=connecting(${state.phase}) peers=${state.peers} seeds=${state.seeds}"
        is P2pStreamingState.Error -> "p2p=error"
        P2pStreamingState.Idle -> "p2p=idle"
    }

    private fun seconds(ms: Long): String = "${(ms.coerceAtLeast(0L) / 100L) / 10.0}s"
    private fun megabytes(bytes: Long): String = "${(bytes / 100_000L) / 10.0}MB"

    private companion object {
        const val SAMPLE_INTERVAL_MS = 5_000L
    }
}
