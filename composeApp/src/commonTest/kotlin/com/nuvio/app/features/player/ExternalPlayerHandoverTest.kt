package com.nuvio.app.features.player

import androidx.compose.ui.Modifier
import com.nuvio.app.features.watchprogress.WatchProgressPlaybackSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExternalPlayerHandoverTest {
    private val launch = PlayerLaunch(
        profileId = 1,
        title = "Series",
        sourceUrl = "torrent://first",
        seasonNumber = 1,
        episodeNumber = 1,
        episodeTitle = "First",
        streamTitle = "Source 1",
        providerName = "Provider",
        videoId = "tt1:1:1",
        parentMetaId = "tt1",
        parentMetaType = "series",
        torrentInfoHash = "first",
    )

    @Test
    fun theResultBelongsToTheEpisodeThatWasHandedOver() {
        val session = WatchProgressPlaybackSession(
            profileId = 1,
            contentType = "series",
            parentMetaId = "tt1",
            parentMetaType = "series",
            videoId = "tt1:1:2",
            title = "Series",
            seasonNumber = 1,
            episodeNumber = 2,
            episodeTitle = "Second",
            lastStreamTitle = "Source 2",
            providerName = "Provider",
            lastSourceUrl = "torrent://second",
        )
        val recorded = launch.forExternalPlayback(
            ExternalPlayerPlaybackRequest(
                sourceUrl = "http://127.0.0.1:8090/stream/2",
                title = "Series",
                playbackSession = session,
                season = 1,
                episode = 2,
            ),
        ).externalPlaybackSession()

        assertEquals(session, recorded)
    }

    @Test
    fun aRequestWithoutASessionFallsBackToTheLaunch() {
        val recorded = launch.forExternalPlayback(
            ExternalPlayerPlaybackRequest(sourceUrl = "https://example.com/2.mkv", title = "Series", episode = 2),
        )
        assertEquals(1, recorded.seasonNumber)
        assertEquals(2, recorded.episodeNumber)
        assertEquals("First", recorded.episodeTitle)
        assertEquals("tt1:1:1", recorded.videoId)
    }

    @Test
    fun aHandoverLastsUntilThisPlayerStartsPlayingAgain() {
        // The pause is still settling: the last playing snapshots do not count as playing again.
        assertTrue(isStillHandedOver(handedOver = true, wasPlaying = true, isPlaying = true))
        assertTrue(isStillHandedOver(handedOver = true, wasPlaying = true, isPlaying = false))
        assertTrue(isStillHandedOver(handedOver = true, wasPlaying = false, isPlaying = false))
        assertFalse(isStillHandedOver(handedOver = true, wasPlaying = false, isPlaying = true))
        assertFalse(isStillHandedOver(handedOver = false, wasPlaying = true, isPlaying = false))
    }

    @Test
    fun aFailedHandoverChangesNothing() {
        val runtime = runtime(opened = false)
        runtime.handOverToExternalPlayer(request)
        assertTrue(runtime.shouldPlay)
        assertFalse(runtime.handedOverToExternalPlayer)
    }

    @Test
    fun afterAHandoverTheOldPositionIsNotSavedUntilPlaybackResumesHere() {
        val runtime = runtime(opened = true)
        runtime.handOverToExternalPlayer(request)
        assertFalse(runtime.shouldPlay)

        runtime.initialSeekApplied = true
        runtime.lastProgressPersistEpochMs = 1L
        runtime.persistPlaybackProgressNow()
        assertEquals(1L, runtime.lastProgressPersistEpochMs)

        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isPlaying = false))
        assertTrue(runtime.handedOverToExternalPlayer)
        runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isLoading = false, isPlaying = true))
        assertFalse(runtime.handedOverToExternalPlayer)
    }

    private val request = ExternalPlayerPlaybackRequest(sourceUrl = "https://example.com/video.mp4", title = "Title")

    // The pending resume seek keeps the handover from writing to the progress repository, which needs a platform.
    private fun runtime(opened: Boolean) = PlayerScreenRuntime(
        PlayerScreenArgs(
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
            onOpenInExternalPlayer = { opened },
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
            initialPositionMs = 60_000L,
            initialProgressFraction = null,
        ),
    )
}
