package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.Modifier
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pSettingsStorage
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Picking the source that is already open: equal values would stop a torrent without ever starting it again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerOpenSourceTest {
    private val hash = "0123456789abcdef0123456789abcdef01234567"
    private val localUrl = "http://127.0.0.1:1/film"
    private val openStream = StreamItem(
        infoHash = hash,
        fileIdx = 2,
        addonName = "Test",
        addonId = "test",
        sources = listOf("tracker:udp://tracker.invalid:1/announce"),
        behaviorHints = StreamBehaviorHints(filename = "film.mkv"),
    )

    @Before
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        listOf("torrent_settings", "nuvio_watch_progress").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        P2pSettingsStorage.initialize(context)
        WatchProgressStorage.initialize(context)
        WatchProgressRepository.clearLocalState()
        P2pSettingsRepository.clearLocalState()
        P2pSettingsRepository.setP2pEnabled(true)
    }

    @After
    fun cleanup() {
        P2pSettingsRepository.clearLocalState()
        WatchProgressRepository.clearLocalState()
    }

    @Test
    fun theOpenTorrentKeepsPlaying() {
        val runtime = runtime()

        runtime.switchToP2pSourceStream(openStream)

        assertEquals(localUrl, runtime.p2pResolvedSourceUrl)
        assertEquals(hash, runtime.activeTorrentInfoHash)
        assertEquals(0, runtime.p2pRetryNonce)
        assertFalse(runtime.showSourcesPanel)
    }

    @Test
    fun afterAnErrorTheSamePickTriesAgain() {
        val runtime = runtime()
        runtime.errorMessage = "error"

        runtime.switchToP2pSourceStream(openStream)

        assertNull(runtime.errorMessage)
        assertEquals(1, runtime.p2pRetryNonce)
        assertFalse(runtime.showSourcesPanel)
    }

    @Test
    fun anotherFileOfTheTorrentIsStillASwitch() {
        val runtime = runtime()

        runtime.switchToP2pSourceStream(openStream.copy(fileIdx = 3))

        assertNull(runtime.p2pResolvedSourceUrl)
        assertEquals(3, runtime.activeTorrentFileIdx)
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
            torrentInfoHash = hash,
            torrentFileIdx = 2,
            torrentFilename = "film.mkv",
            torrentTrackers = listOf("udp://tracker.invalid:1/announce"),
            initialPositionMs = 0L,
            initialProgressFraction = null,
        ),
    ).apply {
        p2pResolvedSourceUrl = localUrl
        initialLoadCompleted = true
        showSourcesPanel = true
    }
}
