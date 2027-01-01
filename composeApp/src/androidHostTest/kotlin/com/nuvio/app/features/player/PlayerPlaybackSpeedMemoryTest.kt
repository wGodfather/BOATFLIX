package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.Modifier
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerPlaybackSpeedMemoryTest {
    @Before
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_player_track_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        PlayerTrackPreferenceStorage.initialize(context)
    }

    @Test
    fun aTitleIsReopenedWithTheSpeedPickedForIt() {
        runtime().keepPlaybackSpeed(1.5f)

        val reopened = runtime().apply { restorePlaybackSpeed() }
        assertEquals(1.5f, reopened.sessionPlaybackSpeed)
        assertNull(PlayerTrackPreferenceStorage.loadPlaybackSpeed("tt1111111"))
        // The speed alone is no track choice: nothing about audio or subtitles is restored because of it.
        assertNull(PlayerTrackPreferenceStorage.load("tt7654321"))
    }

    @Test
    fun normalSpeedForgetsIt() {
        runtime().keepPlaybackSpeed(2f)
        runtime().keepPlaybackSpeed(1f)

        assertNull(PlayerTrackPreferenceStorage.loadPlaybackSpeed("tt7654321"))
        assertEquals(1f, runtime().apply { restorePlaybackSpeed() }.sessionPlaybackSpeed)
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
}
