package com.nuvio.app.features.streams

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.DownloadItem
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.foundation.layout.Column
import com.nuvio.app.features.downloads.downloadSourceKey
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class StreamDownloadButtonTest {
    @get:Rule val compose = createComposeRule()
    private var plays = 0
    private var downloads = 0
    private var buttonLabel = ""

    private fun show(url: String = "https://example.invalid/video.mp4", status: DownloadStatus? = null) {
        compose.setContent {
            buttonLabel = stringResource(when {
                url.endsWith(".m3u8") -> Res.string.downloads_enqueue_unsupported_format
                status != null -> Res.string.streams_download_in_library
                else -> Res.string.streams_download_file
            })
            MaterialTheme {
                CompositionLocalProvider(LocalStreamDownloadAction provides StreamDownloadAction({ downloads++ }, null,
                    status?.let { DownloadItem(id = "test", contentType = "movie", parentMetaId = "movie", parentMetaType = "movie",
                        videoId = "movie", title = "Test", streamTitle = "Test", providerName = "Example", providerAddonId = "example",
                        sourceUrl = url, fileName = "test.mp4", status = it, createdAtEpochMs = 1, updatedAtEpochMs = 1) })) {
                    StreamCard(
                        stream = StreamItem(name = "Test movie 1080p", url = url, addonName = "Example", addonId = "example"),
                        enabled = true, appendInstantServiceToDefaultName = false, showFileSizeBadges = false,
                        showAddonLogo = false, badgePlacement = StreamBadgePlacement.BOTTOM,
                        onClick = { plays++ },
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun downloadButtonDoesNotStartPlayback() {
        show()
        compose.onNodeWithContentDescription(buttonLabel).performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, downloads); assertEquals(0, plays) }
        compose.onNodeWithText("Test movie 1080p").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, downloads); assertEquals(1, plays) }
    }

    @Test fun unsupportedAndroidHlsButtonDoesNotTriggerTheParentRow() {
        show("https://example.invalid/video.m3u8")
        compose.onNodeWithContentDescription(buttonLabel).assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, downloads); assertEquals(0, plays) }
    }

    @Test fun completedDownloadCannotBeReplacedByAnotherButtonTap() {
        show(status = DownloadStatus.Completed)
        compose.onNodeWithTag("download-progress-ring", useUnmergedTree = true).performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, downloads); assertEquals(0, plays) }
    }

    @Test fun progressIsShownOnlyOnTheSelectedSourceForTheSameEpisode() {
        val selected = StreamItem(name = "Selected source", infoHash = "a".repeat(40), fileIdx = 6,
            addonName = "BOAT", addonId = "boat")
        val other = selected.copy(name = "Other source", infoHash = "b".repeat(40))
        val item = DownloadItem(id = "test", contentType = "series", parentMetaId = "reacher", parentMetaType = "series",
            videoId = "reacher:3:6", title = "Reacher", streamTitle = "Selected source", providerName = "BOAT",
            sourceUrl = "magnet:?xt=urn:btih:${"a".repeat(40)}", sourceKey = selected.downloadSourceKey(),
            fileName = "episode.mkv", status = DownloadStatus.Downloading, createdAtEpochMs = 1, updatedAtEpochMs = 1,
            totalBytes = 1000, downloadedBytes = 500)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalStreamDownloadAction provides StreamDownloadAction({ downloads++ }, null, item)) {
                    Column {
                        listOf(selected, other).forEach { stream -> StreamCard(stream, true, false, false, false,
                            StreamBadgePlacement.BOTTOM, onClick = { plays++ }) }
                    }
                }
            }
        }
        compose.onAllNodesWithTag("download-progress-ring", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithText("50%").assertExists()
        compose.onNodeWithTag("download-progress-ring", useUnmergedTree = true).performTouchInput { click() }
        compose.runOnIdle { assertEquals(0, plays); assertEquals(0, downloads) }
    }
}
