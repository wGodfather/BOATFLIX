package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RetryKeepsTrackChoicesTest {
    private class RetryController : PlayerEngineController {
        var retries = 0
        override fun retry() {
            retries += 1
        }
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun seekBy(offsetMs: Long) = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun getAudioTracks(): List<AudioTrack> = emptyList()
        override fun getSubtitleTracks(): List<SubtitleTrack> = emptyList()
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectAudioTrack(index: Int) = Unit
        override fun selectSubtitleTrack(index: Int) = Unit
        override fun setSubtitleUri(url: String) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
    }

    private fun runtime(torrentInfoHash: String? = null) = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = 1,
            title = "Test movie",
            sourceUrl = "https://example.com/video.mkv",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Test provider",
            streamTitle = "Test stream",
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
            videoId = "tt-retry-tracks",
            parentMetaId = "tt-retry-tracks",
            parentMetaType = "movie",
            providerAddonId = null,
            torrentInfoHash = torrentInfoHash,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
            contentLanguage = null,
        ),
    ).apply {
        errorMessage = "connection lost"
        trackPreferenceRestoreApplied = true
        preferredSubtitleSelectionApplied = true
        isUserExplicitSubtitleSelection = true
        selectedAddonSubtitleId = "https://subtitles.example/film.srt"
        useCustomSubtitles = true
    }

    @Test fun `after a retry the stored audio and subtitle choices are applied to the new player`() {
        val controller = RetryController()
        val runtime = runtime().apply {
            playerController = controller
            playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, isCutShort = true, positionMs = 60_000L, durationMs = 6_000_000L)
        }
        runtime.retryAfterPlaybackError()

        assertEquals(1, controller.retries)
        assertNull(runtime.errorMessage)
        assertFalse(runtime.trackPreferenceRestoreApplied)
        assertFalse(runtime.isUserExplicitSubtitleSelection)
        // They must wait for the new player; the interruption is still known, so it is not reported twice.
        assertTrue(runtime.playbackSnapshot.isLoading)
        assertTrue(runtime.playbackSnapshot.isCutShort)
        assertEquals(60_000L, runtime.playbackSnapshot.positionMs)
    }

    @Test fun `a torrent whose engine ended applies them as well`() {
        val runtime = runtime(torrentInfoHash = "0123456789012345678901234567890123456789")
        runtime.retryAfterPlaybackError()
        assertEquals(1, runtime.p2pRetryNonce)
        assertFalse(runtime.trackPreferenceRestoreApplied)
    }
}
