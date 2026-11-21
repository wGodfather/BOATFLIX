package com.nuvio.app.features.streams

import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamResumeStateTest {
    @Test
    fun returningFromPlayerUsesUpdatedTimestampForBannerAndStreamSelection() {
        val launchPosition = 60_000L
        assertEquals(StreamResumeState(positionMs = 60_000L), resolve(progress(60_000L), launchPosition))

        assertEquals(StreamResumeState(positionMs = 120_000L), resolve(progress(120_000L), launchPosition))
    }

    @Test
    fun returningAfterSeekingBackUsesLatestPositionInsteadOfTheLargestPosition() {
        assertEquals(StreamResumeState(positionMs = 30_000L), resolve(progress(30_000L), initialPosition = 60_000L))
    }

    @Test
    fun updatedPercentageReplacesTheLaunchPercentage() {
        assertEquals(StreamResumeState(progressFraction = 0.2f),
            resolve(progress(0L).copy(durationMs = 0L, progressPercent = 20f), initialFraction = 0.1f))
    }

    @Test
    fun localPlaybackPositionReplacesAnOlderPercentageOnlyLaunch() {
        assertEquals(StreamResumeState(positionMs = 120_000L),
            resolve(progress(120_000L), initialFraction = 0.1f))
    }

    @Test
    fun completedPlaybackDoesNotKeepTheOldResumeTimestamp() {
        assertEquals(StreamResumeState(), resolve(progress(600_000L), initialPosition = 60_000L))
        assertEquals(StreamResumeState(),
            resolve(progress(0L).copy(durationMs = 0L, progressPercent = 100f), initialFraction = 0.1f))
    }

    @Test
    fun explicitStartFromBeginningStillSuppressesResume() {
        assertEquals(StreamResumeState(),
            resolveStreamResumeState(progress(120_000L), 60_000L, 0.1f, startFromBeginning = true))
    }

    @Test
    fun launchPositionIsAvailableBeforeSavedProgressLoads() {
        assertEquals(StreamResumeState(positionMs = 60_000L), resolve(null, initialPosition = 60_000L))
        assertEquals(StreamResumeState(progressFraction = 0.1f),
            resolve(null, initialPosition = 60_000L, initialFraction = 0.1f))
    }

    @Test
    fun savedPercentageDoesNotMixWithTheOldLaunchPosition() {
        assertEquals(StreamResumeState(progressFraction = 0.2f),
            resolve(progress(0L).copy(durationMs = 0L, progressPercent = 20f), initialPosition = 60_000L))
    }

    @Test
    fun launchWithoutThePickerUsesTheSavedPercentWhenOnlyAPositionOfZeroWasPassed() {
        // Details passes savedProgress.lastPositionMs, which is 0 for a Trakt row that only has a
        // percent; the downloaded-file shortcut and stream autoplay used that and started at 0.
        val traktRow = progress(0L).copy(durationMs = 0L, progressPercent = 40f)
        assertEquals(
            StreamResumeState(progressFraction = 0.4f),
            launch(saved = traktRow, requestedPosition = 0L, requestedFraction = null),
        )
    }

    @Test
    fun launchWithoutThePickerLooksUpTheSavedProgressOfThatItem() {
        var lookedUp: List<Any?>? = null
        resolveLaunchResumeState(
            videoId = "tt1:2:3",
            parentMetaId = "tt1",
            seasonNumber = 2,
            episodeNumber = 3,
            requestedPositionMs = null,
            requestedProgressFraction = null,
            startFromBeginning = false,
            savedProgress = { videoId, parentMetaId, season, episode ->
                lookedUp = listOf(videoId, parentMetaId, season, episode)
                null
            },
        )
        assertEquals(listOf<Any?>("tt1:2:3", "tt1", 2, 3), lookedUp)
    }

    @Test
    fun launchWithoutThePickerUsesTheSavedPosition() {
        assertEquals(
            StreamResumeState(positionMs = 120_000L),
            launch(saved = progress(120_000L), requestedPosition = 60_000L, requestedFraction = null),
        )
    }

    @Test
    fun launchWithoutThePickerKeepsTheRequestedStartWhenNothingIsSaved() {
        assertEquals(
            StreamResumeState(progressFraction = 0.3f),
            launch(saved = null, requestedPosition = 0L, requestedFraction = 0.3f),
        )
    }

    @Test
    fun launchWithoutThePickerHonoursStartFromBeginning() {
        var consulted = false
        val state = resolveLaunchResumeState(
            videoId = "test-series:1:1",
            parentMetaId = "test-series",
            seasonNumber = 1,
            episodeNumber = 1,
            requestedPositionMs = 0L,
            requestedProgressFraction = null,
            startFromBeginning = true,
            savedProgress = { _, _, _, _ ->
                consulted = true
                progress(120_000L)
            },
        )
        assertEquals(StreamResumeState(), state)
        assertEquals(false, consulted)
    }

    private fun launch(
        saved: WatchProgressEntry?,
        requestedPosition: Long?,
        requestedFraction: Float?,
    ) = resolveLaunchResumeState(
        videoId = "test-series:1:1",
        parentMetaId = "test-series",
        seasonNumber = 1,
        episodeNumber = 1,
        requestedPositionMs = requestedPosition,
        requestedProgressFraction = requestedFraction,
        startFromBeginning = false,
        savedProgress = { _, _, _, _ -> saved },
    )

    private fun resolve(
        progress: WatchProgressEntry?,
        initialPosition: Long? = null,
        initialFraction: Float? = null,
    ) = resolveStreamResumeState(progress, initialPosition, initialFraction, startFromBeginning = false)

    private fun progress(positionMs: Long) = WatchProgressEntry(
        contentType = "series",
        parentMetaId = "test-series",
        parentMetaType = "series",
        videoId = "test-series:1:1",
        title = "Episode",
        seasonNumber = 1,
        episodeNumber = 1,
        lastPositionMs = positionMs,
        durationMs = 600_000L,
        lastUpdatedEpochMs = 1L,
    )
}
