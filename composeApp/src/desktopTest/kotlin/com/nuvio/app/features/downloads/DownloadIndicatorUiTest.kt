package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import java.io.File
import org.junit.Rule
import org.junit.Test

class DownloadIndicatorUiTest {
    @get:Rule val compose = createComposeRule()
    private fun item() = DownloadItem("indicator", "movie", "fixture", "movie", "fixture", "Local fixture",
        streamTitle = "Fixture", providerName = "Local", sourceUrl = "http://127.0.0.1/fixture", fileName = "fixture.mp4",
        status = DownloadStatus.Downloading, downloadedBytes = 50, totalBytes = 100, createdAtEpochMs = 1, updatedAtEpochMs = 1)

    @Test fun newSamplesBetweenClockTicksNeverReturnToMeasuringText() {
        val state = mutableStateOf(item().copy(downloadSpeedBytesPerSecond = 3_145_728,
            speedUpdatedAtEpochMs = DownloadsClock.nowEpochMs()))
        compose.setContent { NuvioTheme {
            Text(downloadSpeedLabel(state.value, rememberDownloadNow(state.value)), Modifier.testTag("speed"))
        } }
        repeat(8) {
            Thread.sleep(80)
            compose.runOnIdle { state.value = state.value.copy(speedUpdatedAtEpochMs = DownloadsClock.nowEpochMs()) }
            compose.onNodeWithTag("speed").assertTextContains("3.0", substring = true)
        }
    }

    @Test fun themedIndicatorAndStalledReadoutRemainReadable() {
        val stalled = item().copy(downloadSpeedBytesPerSecond = 1000, speedUpdatedAtEpochMs = DownloadsClock.nowEpochMs() - 10_000)
        compose.setContent { NuvioTheme {
            Column(Modifier.testTag("indicator-preview").background(MaterialTheme.colorScheme.surface).padding(20.dp)) {
                DownloadProgressRing(stalled)
                val now = rememberDownloadNow(stalled)
                Text(downloadSpeedLabel(stalled, now), Modifier.testTag("speed"), color = MaterialTheme.colorScheme.onSurface)
                Text(downloadEtaLabel(stalled, now), Modifier.testTag("eta"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } }
        compose.onNodeWithText("50%").assertExists()
        compose.onNodeWithTag("speed").assertTextContains("0", substring = true)
        compose.onNodeWithTag("eta").assertTextEquals("—")
        val image = compose.onNodeWithTag("indicator-preview").captureToImage()
        File("build/local-review-1.40").mkdirs()
        org.jetbrains.skia.Image.makeFromBitmap(image.asSkiaBitmap()).use { bitmap ->
            bitmap.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use {
                File("build/local-review-1.40/download-indicator.png").writeBytes(it.bytes)
            }
        }
    }
}
