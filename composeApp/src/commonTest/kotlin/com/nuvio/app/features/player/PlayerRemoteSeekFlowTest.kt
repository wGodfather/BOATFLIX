package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerRemoteSeekFlowTest {
    @Test
    fun targetStaysInsideTheVideoAndBeforeItsEnd() {
        assertEquals(110_000L, remoteSeekTargetMs(100_000L, 10_000L, 600_000L))
        assertEquals(0L, remoteSeekTargetMs(4_000L, -10_000L, 600_000L))
        assertEquals(595_000L, remoteSeekTargetMs(590_000L, 30_000L, 600_000L))
        // In the last seconds Right neither ends the video nor jumps back.
        assertEquals(598_000L, remoteSeekTargetMs(598_000L, 10_000L, 600_000L))
        assertEquals(590_000L, remoteSeekTargetMs(600_000L, -10_000L, 600_000L))
        assertEquals(2_000L, remoteSeekTargetMs(2_000L, 10_000L, 3_000L))
    }

    @Test
    fun severalPressesAreOneSeek() = runTest {
        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller)

        repeat(5) {
            runtime.remoteSeekBy(10_000L)
            advanceTimeBy(200L)
        }
        assertTrue(controller.calls.isEmpty())
        assertEquals(150_000L, runtime.scrubbingPositionMs)
        assertTrue(runtime.isScrubbingTimeline)
        assertEquals("02:30", assertNotNull(runtime.liveGestureFeedback).message)
        assertFalse(runtime.controlsVisible)

        advanceTimeBy(RemoteSeekCommitDelayMs)
        runCurrent()
        assertEquals(listOf("seekTo 150000"), controller.calls)
        assertFalse(runtime.isScrubbingTimeline)
        assertNull(runtime.liveGestureFeedback)
    }

    @Test
    fun theNextPressContinuesFromTheTargetWhileThePlayerStillReportsTheOldPosition() = runTest {
        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller)
        runtime.remoteSeekBy(10_000L)
        advanceTimeBy(RemoteSeekCommitDelayMs + 1L)
        runtime.remoteSeekBy(10_000L)
        advanceTimeBy(RemoteSeekCommitDelayMs + 1L)
        assertEquals(listOf("seekTo 110000", "seekTo 120000"), controller.calls)
    }

    @Test
    fun aCancelledSeekIsNeverSent() = runTest {
        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller)
        runtime.remoteSeekBy(10_000L)

        assertTrue(runtime.cancelRemoteSeek())
        assertFalse(runtime.isScrubbingTimeline)
        assertNull(runtime.scrubbingPositionMs)
        assertNull(runtime.liveGestureFeedback)
        advanceTimeBy(5_000L)
        assertTrue(controller.calls.isEmpty())
        assertFalse(runtime.cancelRemoteSeek())
    }

    @Test
    fun backToTheStartingPointSeeksNothing() = runTest {
        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller)
        runtime.remoteSeekBy(10_000L)
        runtime.remoteSeekBy(-10_000L)
        advanceTimeBy(RemoteSeekCommitDelayMs + 1L)
        assertTrue(controller.calls.isEmpty())
        assertFalse(runtime.isScrubbingTimeline)
    }

    @Test
    fun aLiveStreamMovesByTheStep() = runTest {
        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller, durationMs = 0L)
        runtime.remoteSeekBy(-10_000L)
        runtime.remoteSeekToTenth(5)
        assertEquals(listOf("seekBy -10000"), controller.calls)
        assertFalse(runtime.isScrubbingTimeline)
    }

    @Test
    fun nothingIsAimedOverAnErrorOrWithoutAPlayer() = runTest {
        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller)
        runtime.errorMessage = "error"
        runtime.remoteSeekBy(10_000L)
        runtime.errorMessage = null
        runtime.playerController = null
        runtime.remoteSeekToTenth(3)
        advanceTimeBy(5_000L)
        assertTrue(controller.calls.isEmpty())
        assertFalse(runtime.isScrubbingTimeline)
    }

    @Test
    fun numberKeysJumpToTheirTenth() = runTest {
        assertEquals(7, remoteSeekTenth(Key.Seven))
        assertEquals(0, remoteSeekTenth(Key.NumPad0))
        assertNull(remoteSeekTenth(Key.DirectionRight))

        val controller = RecordingController()
        val runtime = runtime(backgroundScope, controller)
        runtime.remoteSeekToTenth(7)
        advanceTimeBy(RemoteSeekCommitDelayMs + 1L)
        assertEquals(listOf("seekTo 420000"), controller.calls)
    }

    private fun runtime(scope: CoroutineScope, controller: PlayerEngineController, durationMs: Long = 600_000L) =
        PlayerScreenRuntime(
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
        ).apply {
            this.scope = scope
            playerController = controller
            initialLoadCompleted = true
            playbackSnapshot = PlayerPlaybackSnapshot(
                isLoading = false, isPlaying = true, positionMs = 100_000L, durationMs = durationMs,
            )
        }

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
