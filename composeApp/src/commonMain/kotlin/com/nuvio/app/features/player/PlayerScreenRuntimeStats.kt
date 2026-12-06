package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private const val PlayerStatsPollMs = 1_000L

/** Stats overlay menu entry: shows or hides the overlay for this player session. */
internal fun PlayerScreenRuntime.toggleStatsOverlay() {
    statsOverlayVisible = !statsOverlayVisible
    if (!statsOverlayVisible) engineStats = null
}

/** Reads the engine details once a second, only while the overlay is shown. */
@Composable
internal fun PlayerScreenRuntime.PollEngineStatsWhileVisible() {
    val visible = statsOverlayVisible
    val controller = playerController
    LaunchedEffect(visible, controller) {
        if (!visible || controller == null) {
            engineStats = null
            return@LaunchedEffect
        }
        while (true) {
            // An engine that is being released may throw; the overlay then shows what the runtime knows.
            engineStats = runCatching { controller.playbackStats() }.getOrNull()
            delay(PlayerStatsPollMs)
        }
    }
}

/** Overlay lines from the engine details and what the runtime already knows (tracks, buffer, speed, torrent). */
@Composable
internal fun PlayerScreenRuntime.playerStatsLines(torrentStatus: String?): List<String> {
    val offLabel = stringResource(Res.string.compose_action_off)
    val labels = PlayerStatsLabels(
        resolution = stringResource(Res.string.player_stats_resolution),
        videoCodec = stringResource(Res.string.player_stats_video_codec),
        audioCodec = stringResource(Res.string.player_stats_audio_codec),
        audioTrack = stringResource(Res.string.compose_player_audio),
        subtitles = stringResource(Res.string.compose_player_subtitles),
        buffer = stringResource(Res.string.player_stats_buffer),
        droppedFrames = stringResource(Res.string.player_stats_dropped_frames),
        speed = stringResource(Res.string.compose_player_speed),
        torrent = stringResource(Res.string.player_stats_torrent),
    )
    val audioTrack = audioTracks.firstOrNull { it.index == selectedAudioIndex }
        ?: audioTracks.firstOrNull { it.isSelected }
    val subtitleName = if (useCustomSubtitles) {
        selectedAddonSubtitle?.let { addon ->
            listOfNotNull(addon.display.takeIf { it.isNotBlank() }, addon.addonName?.takeIf { it.isNotBlank() })
                .joinToString(" · ")
        }
    } else {
        subtitleTracks.firstOrNull { selectedSubtitleIndex >= 0 && it.index == selectedSubtitleIndex }?.label
    }
    return buildPlayerStatsLines(
        PlayerStatsInput(
            engine = engineStats,
            snapshotVideoWidth = playbackSnapshot.videoWidth,
            snapshotVideoHeight = playbackSnapshot.videoHeight,
            snapshotBufferedAheadMs = playbackSnapshot.bufferedPositionMs - playbackSnapshot.positionMs,
            playbackSpeed = playbackSnapshot.playbackSpeed,
            audioTrackName = audioTrack?.label,
            subtitleName = subtitleName?.takeIf { it.isNotBlank() } ?: offLabel,
            torrentStatus = torrentStatus,
        ),
        labels,
    )
}
