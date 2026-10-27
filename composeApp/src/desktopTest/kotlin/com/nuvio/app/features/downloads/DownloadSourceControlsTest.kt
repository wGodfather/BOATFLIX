package com.nuvio.app.features.downloads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.streams.LocalStreamDownloadAction
import com.nuvio.app.features.streams.StreamDownloadAction
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamCard
import com.nuvio.app.features.streams.StreamBadgePlacement
import java.io.File
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class DownloadSourceControlsTest {
    @get:Rule val compose = createComposeRule()
    private fun fixture() = DownloadItem("selected-source", "movie", "fixture", "movie", "fixture", "Fixture",
        streamTitle = "Fixture", providerName = "Local", sourceUrl = "http://127.0.0.1/fixture", fileName = "fixture.mp4",
        status = DownloadStatus.Downloading, createdAtEpochMs = 1, updatedAtEpochMs = 1)

    @Test fun pauseAndResumeControlOnlyTheSelectedDownload() {
        val item = mutableStateOf(fixture())
        val pauses = mutableListOf<String>(); val resumes = mutableListOf<String>()
        var pause = ""; var resume = ""
        compose.setContent { NuvioTheme {
            pause = stringResource(Res.string.compose_action_pause); resume = stringResource(Res.string.action_resume)
            DownloadSourceControls(item.value, false,
                onPause = { pauses += it; item.value = item.value.copy(status = DownloadStatus.Paused) },
                onResume = { resumes += it; item.value = item.value.copy(status = DownloadStatus.Downloading) },
                onRemove = { error("Pause must not remove files") }, onCancelPreparation = {})
        } }
        compose.onNodeWithContentDescription(pause).performClick()
        compose.onNodeWithContentDescription(resume).performClick()
        assertEquals(listOf("selected-source"), pauses)
        assertEquals(listOf("selected-source"), resumes)
    }

    @Test fun cancellationRequiresConfirmationAndCanBeDismissed() {
        val removed = mutableListOf<String>()
        var cancel = ""; var keep = ""
        compose.setContent { NuvioTheme {
            cancel = stringResource(Res.string.boat_download_cancel); keep = stringResource(Res.string.boat_download_keep)
            DownloadSourceControls(fixture(), false, {}, {}, { removed += it }, {})
        } }
        compose.onNodeWithContentDescription(cancel).performClick()
        assertEquals(emptyList(), removed)
        compose.onNodeWithText(keep).performClick()
        assertEquals(emptyList(), removed)
        compose.onNodeWithContentDescription(cancel).performClick()
        compose.onAllNodesWithText(cancel).onLast().performClick()
        assertEquals(listOf("selected-source"), removed)
    }

    @Test fun sourceCardHasASmallerRingAndShowsLiveControls() {
        val stream = StreamItem(name = "Torrent kaynağı — yerel önizleme", addonName = "Local", addonId = "fixture",
            url = "http://127.0.0.1/fixture")
        val item = fixture().copy(downloadedBytes = 52_428_800, totalBytes = 104_857_600,
            downloadSpeedBytesPerSecond = 1_048_576, speedUpdatedAtEpochMs = DownloadsClock.nowEpochMs())
        compose.setContent { NuvioTheme {
            CompositionLocalProvider(LocalStreamDownloadAction provides StreamDownloadAction({}, null, item)) {
                Column(Modifier.testTag("source-preview").background(MaterialTheme.colorScheme.background)) {
                    StreamCard(stream, true, false, false, false, StreamBadgePlacement.BOTTOM, onClick = {})
                }
            }
        } }
        compose.onNodeWithTag("download-progress-ring", useUnmergedTree = true).assertWidthIsEqualTo(44.dp)
        compose.onNodeWithText("50%", useUnmergedTree = true).assertExists()
        // The pill keeps the whole readout on single lines: a compact speed and a duration-only ETA.
        compose.onNodeWithTag("download-source-panel", useUnmergedTree = true).assertWidthIsEqualTo(DownloadSourceSlotWidth)
        compose.onNodeWithTag("download-source-speed", useUnmergedTree = true).assertTextContains("1.0", substring = true)
        compose.onNodeWithTag("download-source-eta", useUnmergedTree = true).assertTextContains("50", substring = true)
        compose.onNodeWithTag("download-source-pause", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("download-source-cancel", useUnmergedTree = true).assertExists()
        val image = compose.onNodeWithTag("source-preview").captureToImage()
        File("build/local-review-1.40").mkdirs()
        org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap()).use { bitmap ->
            bitmap.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use {
                File("build/local-review-1.40/source-controls-preview.png").writeBytes(it.bytes)
            }
        }
    }
}
