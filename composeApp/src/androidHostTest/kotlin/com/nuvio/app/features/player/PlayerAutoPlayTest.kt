package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.i18n.localizedP2pUnknownTorrentError
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsUiState
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.p2p.P2pStreamingState
import com.nuvio.app.features.player.skip.NextEpisodeThresholdMode
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.v151_player_torrent_failed
import org.jetbrains.compose.resources.getString
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertSame
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerAutoPlayTest {
    @get:Rule
    val compose = createComposeRule()
    private val scope = CoroutineScope(StandardTestDispatcher())
    private val episodes = (1..8).map {
        MetaVideo(id = "autoplay-test:1:$it", title = "Episode $it", season = 1, episode = it)
    }
    private val nearEnd = PlayerPlaybackSnapshot(
        isLoading = false, isPlaying = false, positionMs = 1_190_000L, durationMs = 1_200_000L,
    )

    @After
    fun cleanup() {
        scope.cancel()
        WatchProgressRepository.clearLocalState()
    }

    @Test
    fun freshEpisodeSnapshotDoesNotStartAnotherAutoPlay() {
        val runtime = startRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        compose.runOnIdle { assertTrue(runtime.nextEpisodeAutoPlaySearching) }
        switchEpisode(runtime, 2)
        compose.runOnIdle {
            runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 0L))
        }
        compose.runOnIdle {
            assertEquals(2, runtime.activeEpisodeNumber)
            assertFalse(runtime.nextEpisodeAutoPlaySearching)
        }
    }

    @Test
    fun loadingSnapshotsCannotStartAutoPlayForAnEpisodeThatHasNotPlayed() {
        val runtime = startRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        compose.runOnIdle { assertTrue(runtime.nextEpisodeAutoPlaySearching) }
        for (episode in 2..4) {
            switchEpisode(runtime, episode)
            compose.runOnIdle {
                runtime.updatePlaybackSnapshot(nearEnd.copy(isLoading = true))
            }
            compose.runOnIdle {
                assertEquals(episode + 1, runtime.nextEpisodeInfo?.episode)
                assertFalse(runtime.nextEpisodeAutoPlaySearching)
            }
        }
    }

    @Test
    fun freshPositionCancelsAnAutomaticRequest() {
        val runtime = startRuntime()
        switchEpisode(runtime, 2)
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        val autoPlayJob = compose.runOnIdle {
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
            runtime.nextEpisodeAutoPlayJob
        }
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 0L)) }
        compose.runOnIdle {
            assertFalse(runtime.showNextEpisodeCard)
            assertFalse(runtime.nextEpisodeAutoPlaySearching)
            assertTrue(autoPlayJob?.isCancelled == true)
        }
    }

    @Test
    fun loadingEndedSnapshotCannotStartAutoPlay() {
        val runtime = startRuntime()
        switchEpisode(runtime, 2)
        compose.runOnIdle {
            runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(isEnded = true, isLoading = true))
        }
        compose.runOnIdle {
            assertEquals(3, runtime.nextEpisodeInfo?.episode)
            assertFalse(runtime.nextEpisodeAutoPlaySearching)
        }
    }

    @Test
    fun sameUrlAcrossEpisodesResetsThePreviousEndPosition() {
        val runtime = startRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        for (episode in 2..4) {
            switchEpisode(runtime, episode, runtime.activeSourceUrl)
            compose.runOnIdle {
                assertEquals(0L, runtime.playbackSnapshot.positionMs)
                assertEquals(episode + 1, runtime.nextEpisodeInfo?.episode)
                assertFalse(runtime.nextEpisodeAutoPlaySearching)
            }
        }
    }

    @Test
    fun lateSnapshotsCannotAdvanceAcrossTheSeason() {
        val runtime = startRuntime()
        val previousKey = runtime.activePlaybackKey
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        switchEpisode(runtime, 2)
        for (episode in 3..7) {
            compose.runOnIdle {
                assertFalse(runtime.updatePlaybackSnapshot(nearEnd.copy(isEnded = true), previousKey))
                runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = episode * 1_000L))
            }
            compose.runOnIdle {
                assertEquals(2, runtime.activeEpisodeNumber)
                assertEquals(3, runtime.nextEpisodeInfo?.episode)
                assertFalse(runtime.nextEpisodeAutoPlaySearching)
                assertNull(runtime.nextEpisodeAutoPlayJob)
            }
        }
    }

    @Test
    fun lateSnapshotsDoNotCancelTheCurrentEpisodesAutoPlay() {
        val runtime = startRuntime()
        val previousKey = runtime.activePlaybackKey
        switchEpisode(runtime, 2)
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        val job = compose.runOnIdle { runtime.nextEpisodeAutoPlayJob }
        compose.runOnIdle {
            assertFalse(runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 0L), previousKey))
        }
        compose.runOnIdle {
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
            assertSame(job, runtime.nextEpisodeAutoPlayJob)
            assertTrue(job?.isActive == true)
        }
    }

    @Test
    fun manualNextEpisodeRequestSurvivesPositionUpdates() {
        val runtime = startRuntime()
        compose.runOnIdle { runtime.playNextEpisode() }
        val job = compose.runOnIdle { runtime.nextEpisodeAutoPlayJob }
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 0L)) }
        compose.runOnIdle {
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
            assertSame(job, runtime.nextEpisodeAutoPlayJob)
            assertTrue(job?.isActive == true)
        }
    }

    @Test
    fun endedAndThresholdUpdatesKeepASingleAutoPlayRequest() {
        val runtime = startRuntime()
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd) }
        val job = compose.runOnIdle { runtime.nextEpisodeAutoPlayJob }
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd.copy(isEnded = true)) }
        compose.runOnIdle {
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
            assertSame(job, runtime.nextEpisodeAutoPlayJob)
            assertTrue(job?.isActive == true)
        }
    }

    @Test
    fun autoPlayWaitsForTheInitialSeekToFinish() {
        val runtime = startRuntime()
        compose.runOnIdle {
            runtime.initialSeekApplied = false
            runtime.updatePlaybackSnapshot(nearEnd)
        }
        compose.runOnIdle {
            assertFalse(runtime.nextEpisodeAutoPlaySearching)
            runtime.initialSeekApplied = true
        }
        compose.runOnIdle { assertTrue(runtime.nextEpisodeAutoPlaySearching) }
    }

    @Test
    fun shortEpisodesStartAutoPlayAtZeroWithMinutesThreshold() {
        val runtime = startRuntime(PlayerSettingsUiState(
            skipIntroEnabled = false,
            streamAutoPlayNextEpisodeEnabled = true,
            streamReuseLastLinkEnabled = false,
            nextEpisodeThresholdMode = NextEpisodeThresholdMode.MINUTES_BEFORE_END,
            nextEpisodeThresholdMinutesBeforeEnd = 2f,
        ))
        for (episode in 1..4) {
            if (episode > 1) switchEpisode(runtime, episode)
            compose.runOnIdle {
                runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(
                    isLoading = false, positionMs = 0L, durationMs = 90_000L,
                ))
            }
            compose.runOnIdle {
                assertEquals(episode + 1, runtime.nextEpisodeInfo?.episode)
                assertTrue(runtime.nextEpisodeAutoPlaySearching)
            }
        }
    }

    @Test
    fun savedProgressInsideTheMinutesThresholdImmediatelyStartsAutoPlay() {
        val runtime = startRuntime(PlayerSettingsUiState(
            skipIntroEnabled = false,
            streamAutoPlayNextEpisodeEnabled = true,
            streamReuseLastLinkEnabled = false,
            nextEpisodeThresholdMode = NextEpisodeThresholdMode.MINUTES_BEFORE_END,
            nextEpisodeThresholdMinutesBeforeEnd = 2f,
        ))
        compose.runOnIdle {
            WatchProgressRepository.upsertPlaybackProgress(
                session = runtime.playbackSession.copy(videoId = episodes[1].id, episodeNumber = 2),
                snapshot = PlayerPlaybackSnapshot(isLoading = false, positionMs = 510_000L, durationMs = 600_000L),
                syncRemote = false,
            )
        }
        switchEpisode(runtime, 2)
        compose.runOnIdle {
            assertEquals(510_000L, runtime.activeInitialPositionMs)
            runtime.updatePlaybackSnapshot(PlayerPlaybackSnapshot(
                isLoading = false, positionMs = runtime.activeInitialPositionMs, durationMs = 600_000L,
            ))
        }
        compose.runOnIdle {
            assertEquals(3, runtime.nextEpisodeInfo?.episode)
            assertTrue(runtime.nextEpisodeAutoPlaySearching)
        }
    }

    @Test
    fun sourcesOfTheNextEpisodeAreLookedUpBeforeAutoPlayBegins() {
        val runtime = startRuntime()
        // 20 min episode: auto-play begins at 99 % (19:48), the search at 95 % (19:00).
        compose.runOnIdle { runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 1_130_000L)) }
        compose.runOnIdle {
            assertNull(runtime.nextEpisodeSearchedVideoId)
            runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 1_145_000L))
        }
        compose.runOnIdle {
            assertEquals(episodes[1].id, runtime.nextEpisodeSearchedVideoId)
            assertFalse(runtime.nextEpisodeAutoPlaySearching)
            assertFalse(runtime.showNextEpisodeCard)
        }
        switchEpisode(runtime, 2)
        compose.runOnIdle { assertNull(runtime.nextEpisodeSearchedVideoId) }
    }

    @Test
    fun theEpisodesPanelKeepsItsOwnResults() {
        val runtime = startRuntime()
        compose.runOnIdle {
            runtime.showEpisodesPanel = true
            runtime.updatePlaybackSnapshot(nearEnd.copy(positionMs = 1_145_000L))
        }
        compose.runOnIdle { assertNull(runtime.nextEpisodeSearchedVideoId) }
    }

    @Test
    fun anAutoPlayedNextEpisodeTriesItsNextSourceAfterAnError() {
        val runtime = startRuntime()
        val first = "https://example.com/episode-2-first.mp4"
        val second = StreamItem(
            name = "Second", url = "https://example.com/episode-2-second.mp4", addonName = "Test", addonId = "test",
        )
        PlayerAutoPlayFallbackStore.arm(first, listOf(second))
        switchEpisode(runtime, 2, first)

        compose.runOnIdle { runtime.errorMessage = "error" }

        compose.waitUntil(timeoutMillis = 10_000L) { runtime.activeSourceUrl == second.url }
        compose.runOnIdle {
            assertEquals(2, runtime.activeEpisodeNumber)
            assertNull(runtime.errorMessage)
        }
    }

    @Test
    fun aTorrentFailureWithoutAReasonSaysWhatToDo() {
        val runtime = startRuntime()
        compose.runOnIdle {
            runtime.activeTorrentInfoHash = "0123456789abcdef0123456789abcdef01234567"
            runtime.p2pStreamingState = P2pStreamingState.Error(localizedP2pUnknownTorrentError())
        }
        val expected = runBlocking { getString(Res.string.v151_player_torrent_failed) }
        compose.waitUntil(timeoutMillis = 10_000L) { runtime.errorMessage != null }
        compose.runOnIdle { assertEquals(expected, runtime.errorMessage) }
    }

    @Test
    fun incompleteMetadataJumpsToTheNextListedEpisode() {
        val next = PlayerNextEpisodeRules.resolveNextEpisode(
            videos = listOf(episodes[0], episodes[3], episodes[4]),
            currentSeason = 1,
            currentEpisode = 1,
        )
        assertEquals(4, next?.episode)
    }

    private fun startRuntime(settings: PlayerSettingsUiState? = null): PlayerScreenRuntime {
        WatchProgressRepository.clearLocalState()
        val runtime = runtime()
        if (settings != null) runtime.playerSettingsUiState = settings
        compose.setContent { runtime.BindPlayerRuntimeEffects() }
        compose.runOnIdle { assertEquals(2, runtime.nextEpisodeInfo?.episode) }
        return runtime
    }

    private fun switchEpisode(runtime: PlayerScreenRuntime, episode: Int, url: String = "https://example.com/episode-$episode.mp4") {
        compose.runOnIdle {
            runtime.switchToEpisodeStream(
                StreamItem(url = url, addonName = "Test", addonId = "test"),
                episodes[episode - 1],
            )
        }
        compose.waitForIdle()
    }

    private fun runtime() = PlayerScreenRuntime(
        PlayerScreenArgs(
            profileId = ProfileRepository.activeProfileId,
            title = "Series",
            sourceUrl = "https://example.com/episode-1.mp4",
            sourceAudioUrl = null,
            sourceHeaders = emptyMap(),
            sourceResponseHeaders = emptyMap(),
            streamType = null,
            providerName = "Test",
            streamTitle = "Episode 1",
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
            seasonNumber = 1,
            episodeNumber = 1,
            episodeTitle = "Episode 1",
            episodeThumbnail = null,
            contentType = "series",
            videoId = "autoplay-test:1:1",
            parentMetaId = "autoplay-test",
            parentMetaType = "series",
            providerAddonId = "test",
            torrentInfoHash = null,
            torrentFileIdx = null,
            torrentFilename = null,
            torrentTrackers = emptyList(),
            initialPositionMs = 0L,
            initialProgressFraction = null,
        ),
    ).apply {
        scope = this@PlayerAutoPlayTest.scope
        playerSettingsUiState = PlayerSettingsUiState(
            skipIntroEnabled = false,
            streamAutoPlayNextEpisodeEnabled = true,
            streamReuseLastLinkEnabled = false,
        )
        metaUiState = MetaDetailsUiState(meta = MetaDetails(
            id = "autoplay-test", type = "series", name = "Series", videos = episodes,
        ))
    }

}
