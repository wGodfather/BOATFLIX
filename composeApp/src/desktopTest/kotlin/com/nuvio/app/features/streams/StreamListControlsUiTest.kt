package com.nuvio.app.features.streams

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.PlayerSettingsRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_streams_show_non_torrent_title
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamListControlsUiTest {
    @get:Rule val compose = createComposeRule()

    private fun torrent(name: String, hash: Char, release: String? = null) = StreamItem(name = name, addonName = "Example",
        addonId = "addon:example", infoHash = hash.toString().repeat(40), seeders = 100, behaviorHints = StreamBehaviorHints(bingeGroup = release))

    private fun state(vararg streams: StreamItem, ranking: StreamRanking = StreamRanking()) = StreamsUiState(
        requestToken = "request", groups = listOf(AddonStreamGroup("Example", "addon:example", streams.toList())), ranking = ranking)

    @Composable
    private fun Sources(state: StreamsUiState, onRetry: () -> Unit = {}) = NuvioTheme {
        StreamList(
            uiState = state, debridEnabled = false, appendInstantServiceToDefaultName = false,
            onStreamSelected = { _, _, _ -> }, onStreamLongPress = {}, onStreamSecondaryClick = { _, _ -> },
            resumePositionMs = null, resumeProgressFraction = null, modifier = Modifier.fillMaxSize(), onRetry = onRetry,
        )
    }

    @Test fun quickFilterNarrowsTheListAndASecondPressShowsEverythingAgain() {
        val fourK = "Example 2160p [20 GB]"
        val fullHd = "Example 1080p [8 GB]"
        compose.setContent { Sources(state(torrent(fourK, 'a'), torrent(fullHd, 'b'))) }
        compose.onNodeWithText(fullHd).assertExists()
        compose.onNodeWithText("4K").performClick()
        compose.onNodeWithText(fourK).assertExists()
        compose.onNodeWithText(fullHd).assertDoesNotExist()
        compose.onNodeWithText("4K").performClick()
        compose.onNodeWithText(fullHd).assertExists()
    }

    @Test fun filtersAndReleaseMarkAppearOnlyWhenTheyTellSourcesApart() {
        val ranking = StreamRanking(lastReleaseGroup = "release-a")
        compose.setContent {
            Sources(state(torrent("One 1080p [8 GB]", 'a', "release-a"), torrent("Two 1080p [8 GB]", 'b', "release-b"), ranking = ranking))
        }
        compose.onNodeWithText("1080p").assertDoesNotExist()
        compose.onAllNodesWithTag("source-same-release", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test fun hiddenDirectSourcesCanBeTurnedOnFromTheEmptyScreen() {
        PlayerSettingsRepository.ensureLoaded()
        PlayerSettingsRepository.setStreamShowNonTorrentSources(false)
        try {
            val direct = StreamItem(name = "Direct", addonName = "Example", addonId = "addon:example", url = "https://example.invalid/video.mp4")
            val filtered = FilteredStream(direct, StreamFilterReason.NotTorrent, needsVerification = true)
            var reloads = 0
            var label = ""
            compose.setContent {
                label = stringResource(Res.string.settings_streams_show_non_torrent_title)
                Sources(state().copy(filteredStreams = listOf(filtered), emptyStateReason = StreamsEmptyStateReason.AllStreamsFiltered)) { reloads++ }
            }
            compose.onNodeWithText(label).performClick()
            compose.runOnIdle {
                assertEquals(1, reloads)
                assertTrue(PlayerSettingsRepository.uiState.value.streamShowNonTorrentSources)
            }
        } finally {
            PlayerSettingsRepository.setStreamShowNonTorrentSources(false)
        }
    }
}
