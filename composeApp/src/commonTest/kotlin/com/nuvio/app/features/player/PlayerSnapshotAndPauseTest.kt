package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerSnapshotAndPauseTest {
    private val ended = PlayerPlaybackSnapshot(
        isLoading = false, isEnded = true, positionMs = 7_200_000L, durationMs = 7_200_000L,
    )

    @Test
    fun controlsHiddenAfterTheEndStayHidden() {
        val runtime = runtime()
        runtime.onPlaybackSnapshot(ended, cutShortMessage = "")
        assertTrue(runtime.controlsVisible)
        assertFalse(runtime.shouldPlay)

        // BACK on a TV remote hides them; the engine keeps reporting the ended film.
        runtime.controlsVisible = false
        runtime.onPlaybackSnapshot(ended, cutShortMessage = "")
        assertFalse(runtime.controlsVisible)
    }

    @Test
    fun everyNewEndOpensTheControlsAgain() {
        val runtime = runtime()
        runtime.onPlaybackSnapshot(ended, cutShortMessage = "")
        runtime.controlsVisible = false
        runtime.onPlaybackSnapshot(ended.copy(isEnded = false, isPlaying = true, positionMs = 1_000L), cutShortMessage = "")
        runtime.onPlaybackSnapshot(ended, cutShortMessage = "")
        assertTrue(runtime.controlsVisible)
    }

    @Test
    fun pauseWhileTheVideoWaitsForDataPauses() {
        val runtime = runtime()
        val controller = RecordingController().also { runtime.playerController = it }
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = true, isPlaying = false, durationMs = 60_000L)

        runtime.togglePlayback()
        assertFalse(runtime.shouldPlay)
        runtime.togglePlayback()
        assertTrue(runtime.shouldPlay)
        assertEquals(listOf("pause", "play"), controller.calls)
    }

    @Test
    fun aPausedOrEndedVideoIsNotRequested() {
        val runtime = runtime()
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, isPlaying = false, durationMs = 60_000L)
        assertFalse(runtime.isPlaybackRequested)
        runtime.playbackSnapshot = ended.copy(isLoading = true)
        assertFalse(runtime.isPlaybackRequested)
    }

    private fun runtime() = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Film",
            sourceUrl = "https://example.com/film.mp4",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Test",
            streamTitle = "Film",
            streamSubtitle = null,
            initialBingeGroup = null,
            pauseDescription = null,
            onBack = {},
            onOpenInExternalPlayer = null,
            onOpenExternalUrl = null,
            modifier = Modifier,
            logo = null,
            poster = null,
            background = null,
            seasonNumber = null,
            episodeNumber = null,
            episodeTitle = null,
            episodeThumbnail = null,
            contentType = "movie",
            videoId = "tt7654321",
            parentMetaId = "tt7654321",
            parentMetaType = "movie",
            providerAddonId = "test",
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
        ),
    )

    private class RecordingController : PlayerEngineController {
        val calls = mutableListOf<String>()
        override fun play() { calls += "play" }
        override fun pause() { calls += "pause" }
        override fun seekTo(positionMs: Long) { calls += "seekTo $positionMs" }
        override fun seekBy(offsetMs: Long) { calls += "seekBy $offsetMs" }
        override fun retry() { calls += "retry" }
        override fun setPlaybackSpeed(speed: Float) { calls += "speed $speed" }
        override fun getAudioTracks() = emptyList<AudioTrack>()
        override fun getSubtitleTracks() = emptyList<SubtitleTrack>()
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectAudioTrack(index: Int) = Unit
        override fun selectSubtitleTrack(index: Int) = Unit
        override fun setSubtitleUri(url: String) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
    }
}
