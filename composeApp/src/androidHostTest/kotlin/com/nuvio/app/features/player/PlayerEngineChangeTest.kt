package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watchprogress.WatchProgressStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The player engine reports an address of its own for a torrent, and may be replaced in the middle of a film. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerEngineChangeTest {
    @get:Rule
    val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val engineUrl = "http://127.0.0.1:1/stream/token"
    private val subtitle = AddonSubtitle(
        id = "english",
        url = "https://example.com/english.srt",
        language = "en",
        display = "English",
        addonName = "Test",
    )

    @Before
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        listOf("nuvio_player_track_preferences", "nuvio_watch_progress", "nuvio_player_settings").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        PlayerTrackPreferenceStorage.initialize(context)
        PlayerSettingsStorage.initialize(context)
        WatchProgressStorage.initialize(context)
        WatchProgressRepository.clearLocalState()
    }

    @After
    fun cleanup() {
        scope.cancel()
        WatchProgressRepository.clearLocalState()
    }

    @Test
    fun aTorrentKnownOnlyByItsPercentageStartsThere() {
        val runtime = torrentRuntime(initialProgressFraction = 0.5f)
        val controller = playTorrent(runtime)

        compose.runOnIdle {
            assertEquals(listOf(600_000L), controller.seeks)
            // Without this nothing of the film is saved while it plays.
            assertTrue(runtime.initialSeekApplied)
        }
    }

    @Test
    fun aTorrentGetsMediaControls() {
        val controller = playTorrent(torrentRuntime())

        compose.runOnIdle { assertEquals("Film", controller.nowPlaying?.title) }
    }

    @Test
    fun aTorrentAsksOnlyForTheRestOfTheFilm() {
        assertEquals(0.5f, torrentRuntime(initialProgressFraction = 0.5f).startFractionOrNull())
        assertEquals(null, torrentRuntime().startFractionOrNull())
    }

    @Test
    fun theChosenTracksMoveToTheEngineThatTakesOver() {
        val runtime = torrentRuntime()
        val first = RecordingController(listOf(audio(0, "a", "Türkçe", "tr"), audio(1, "b", "English", "en")))
        takeOver(runtime, first)
        runtime.persistAudioPreference(first.tracks[1])
        runtime.selectAddonSubtitle(subtitle)

        // The other engine numbers its tracks in its own way.
        val second = RecordingController(listOf(audio(0, "1", "Türkçe", "tr"), audio(1, "2", "English 5.1", "en")))
        takeOver(runtime, second)
        runtime.refreshTracks()

        assertEquals(listOf(subtitle.url), second.subtitleUrls)
        assertEquals(subtitle.url, runtime.selectedAddonSubtitle?.url)
        assertEquals(1, second.audioSelections.lastOrNull())
    }

    @Test
    fun theSameEngineKeepsItsTracks() {
        val runtime = torrentRuntime()
        val controller = RecordingController()
        takeOver(runtime, controller)
        runtime.selectAddonSubtitle(subtitle)

        takeOver(runtime, controller)
        runtime.refreshTracks()

        assertEquals(listOf(subtitle.url), controller.subtitleUrls)
    }

    private fun playTorrent(runtime: PlayerScreenRuntime): RecordingController {
        val controller = RecordingController()
        compose.setContent { runtime.BindPlayerRuntimeEffects() }
        compose.runOnIdle {
            runtime.p2pResolvedSourceUrl = engineUrl
            runtime.playerController = controller
            runtime.playerControllerSourceUrl = engineUrl
            runtime.updatePlaybackSnapshot(
                PlayerPlaybackSnapshot(isLoading = false, durationMs = 1_200_000L),
            )
        }
        compose.waitForIdle()
        return controller
    }

    /** As the player surface reports a controller. */
    private fun takeOver(runtime: PlayerScreenRuntime, controller: PlayerEngineController) {
        runtime.onControllerReplaced(controller, engineUrl)
        runtime.playerController = controller
        runtime.playerLifecycleController = controller
        runtime.playerControllerSourceUrl = engineUrl
        runtime.playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false)
    }

    private fun audio(index: Int, id: String, label: String, language: String) =
        AudioTrack(index = index, id = id, label = label, language = language, isSelected = index == 0)

    private fun torrentRuntime(initialProgressFraction: Float? = null) = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = ProfileRepository.activeProfileId,
            title = "Film",
            sourceUrl = "torrent://0123456789abcdef0123456789abcdef01234567",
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
            videoId = "engine-test",
            parentMetaId = "engine-test",
            parentMetaType = "movie",
            providerAddonId = "test",
            torrentInfoHash = "0123456789abcdef0123456789abcdef01234567",
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = initialProgressFraction,
        ),
    ).apply {
        scope = this@PlayerEngineChangeTest.scope
        playerSettingsUiState = PlayerSettingsUiState(skipIntroEnabled = false, preferredSubtitleLanguage = "en")
        addonSubtitles = listOf(subtitle)
    }

    private class RecordingController(val tracks: List<AudioTrack> = emptyList()) : PlayerEngineController {
        val seeks = mutableListOf<Long>()
        val subtitleUrls = mutableListOf<String>()
        val audioSelections = mutableListOf<Int>()
        var nowPlaying: PlayerNowPlayingInfo? = null

        override fun seekTo(positionMs: Long) {
            seeks += positionMs
        }

        override fun setSubtitleUri(url: String) {
            subtitleUrls += url
        }

        override fun selectAudioTrack(index: Int) {
            audioSelections += index
        }

        override fun updateNowPlayingMetadata(info: PlayerNowPlayingInfo) {
            nowPlaying = info
        }

        override fun getAudioTracks() = tracks
        override fun getSubtitleTracks() = emptyList<SubtitleTrack>()
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekBy(offsetMs: Long) = Unit
        override fun retry() = Unit
        override fun setPlaybackSpeed(speed: Float) = Unit
        override fun applyAudioLanguagePreferences(languages: List<String>) = Unit
        override fun selectSubtitleTrack(index: Int) = Unit
        override fun clearExternalSubtitle() = Unit
        override fun clearExternalSubtitleAndSelect(trackIndex: Int) = Unit
    }
}
