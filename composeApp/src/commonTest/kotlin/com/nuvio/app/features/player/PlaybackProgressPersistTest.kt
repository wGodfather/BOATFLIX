package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackProgressPersistTest {

    @Test
    fun aCrashLosesAtMostAShortStretchOfPlayback() {
        // Was 60 s: a crash or a kill in the background lost up to a minute (and the first minute entirely).
        assertTrue(PlaybackProgressPersistIntervalMs in 1L..15_000L)
        assertTrue(PlaybackProgressTickCheckIntervalMs < PlaybackProgressPersistIntervalMs)
    }

    @Test
    fun playingWritesOncePerInterval() {
        val armedAt = 1_000_000L
        assertEquals(
            PlaybackProgressTick.Skip,
            playbackProgressTick(
                nowEpochMs = armedAt + PlaybackProgressPersistIntervalMs - 1L,
                lastPersistEpochMs = armedAt,
                isPlaying = true,
                initialSeekApplied = true,
            ),
        )
        assertEquals(
            PlaybackProgressTick.Persist,
            playbackProgressTick(
                nowEpochMs = armedAt + PlaybackProgressPersistIntervalMs,
                lastPersistEpochMs = armedAt,
                isPlaying = true,
                initialSeekApplied = true,
            ),
        )
    }

    @Test
    fun firstPlayingTickOnlyStartsTheInterval() {
        assertEquals(
            PlaybackProgressTick.Arm,
            playbackProgressTick(
                nowEpochMs = 5_000_000L,
                lastPersistEpochMs = 0L,
                isPlaying = true,
                initialSeekApplied = true,
            ),
        )
    }

    @Test
    fun nothingIsWrittenWhilePausedOrBeforeTheResumeSeek() {
        val longAgo = 1_000L
        val now = longAgo + 10 * PlaybackProgressPersistIntervalMs
        assertEquals(
            PlaybackProgressTick.Skip,
            playbackProgressTick(now, longAgo, isPlaying = false, initialSeekApplied = true),
        )
        // Before the resume seek the position is still the pre-seek one (near 0); writing it would
        // replace the saved resume point with a newer, earlier position.
        assertEquals(
            PlaybackProgressTick.Skip,
            playbackProgressTick(now, longAgo, isPlaying = true, initialSeekApplied = false),
        )
    }

    @Test
    fun runtimeDoesNotSaveThePreSeekPositionOverTheResumePoint() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(initialPositionMs = 1_500_000L))
        assertEquals(false, runtime.initialSeekApplied)
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(
            isLoading = false,
            isPlaying = true,
            positionMs = 4_000L,
            durationMs = 2_700_000L,
        )
        runtime.lastProgressPersistEpochMs = 1L

        runtime.persistPlaybackProgressTick()
        runtime.persistPlaybackProgressNow()

        // A save would have moved the timestamp; neither path wrote anything.
        assertEquals(1L, runtime.lastProgressPersistEpochMs)
    }

    @Test
    fun anotherSourcePickedDuringASlowStartKeepsTheResumePoint() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(initialPositionMs = 1_500_000L))
        assertEquals(1_500_000L, runtime.positionForSourceSwitch())

        // Once the source has started, zero is where the user is.
        runtime.initialLoadCompleted = true
        assertEquals(0L, runtime.positionForSourceSwitch())
    }

    @Test
    fun keepWaitingHidesTheOfferAndStopsAutoPlayFromSwitching() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(initialPositionMs = 0L))
        runtime.startStallOffered = true
        runtime.startWaitedMs = 30_000L
        assertTrue(runtime.tvOverlayOpen)

        runtime.keepWaitingForStart()

        assertEquals(false, runtime.startStallOffered)
        assertEquals(false, runtime.tvOverlayOpen)
        assertEquals(30_000L, runtime.startKeptWaitingAtMs)
        assertTrue(runtime.startStallAnswered)
    }

    @Test
    fun runtimeArmsTheIntervalOnTheFirstPlayingTick() {
        val runtime = PlayerScreenRuntime(testPlayerScreenArgs(initialPositionMs = 0L))
        assertTrue(runtime.initialSeekApplied)
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(
            isLoading = false,
            isPlaying = true,
            positionMs = 4_000L,
            durationMs = 2_700_000L,
        )

        runtime.persistPlaybackProgressTick()

        assertTrue(runtime.lastProgressPersistEpochMs > 0L)
    }

    private fun testPlayerScreenArgs(initialPositionMs: Long) = PlayerScreenArgs(
        profileId = 1,
        title = "Title",
        sourceUrl = "https://example.com/video.mp4",
        sourceAudioUrl = null,
        sourceHeaders = emptyMap(),
        sourceResponseHeaders = emptyMap(),
        streamType = null,
        providerName = "Provider",
        streamTitle = "Source",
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
        videoId = "tt1234567",
        parentMetaId = "tt1234567",
        parentMetaType = "movie",
        providerAddonId = null,
        torrentInfoHash = null,
        torrentFileIdx = null,
        torrentFilename = null,
        torrentTrackers = emptyList(),
        initialPositionMs = initialPositionMs,
        initialProgressFraction = null,
    )
}
