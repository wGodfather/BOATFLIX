package com.nuvio.app.features.streams

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.downloads.downloadSourceKey
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.streams_download_file
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class StreamDownloadActionUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun hoveringThenStartingDownloadKeepsTheSourceScreenAlive() {
        val first = StreamItem(name = "Local source A", infoHash = "a".repeat(40), addonName = "Fixture", addonId = "fixture")
        val second = first.copy(name = "Local source B", infoHash = "b".repeat(40))
        val preparing = mutableStateOf<String?>(null)
        val clicks = mutableListOf<StreamItem>()
        var downloadLabel = ""
        compose.setContent { NuvioTheme {
            downloadLabel = stringResource(Res.string.streams_download_file)
            CompositionLocalProvider(LocalStreamDownloadAction provides StreamDownloadAction(
                onDownload = { clicks += it; preparing.value = it.downloadSourceKey() },
                preparingSourceKey = preparing.value, existingDownload = null,
            )) {
                Column(Modifier.fillMaxSize()) {
                    listOf(first, second).forEachIndexed { index, stream ->
                        StreamCard(stream, true, false, false, false, StreamBadgePlacement.BOTTOM,
                            onClick = { error("Download action must not start playback") },
                            modifier = Modifier.testTag("source-$index"))
                    }
                }
            }
        } }
        val button = compose.onNode(hasContentDescription(downloadLabel) and hasAnyAncestor(hasTestTag("source-0")))
        button.performMouseInput { enter(center) }
        // Exercise the hover delay before replacing the button with progress.
        Thread.sleep(800)
        compose.waitForIdle()
        compose.onAllNodes(isPopup()).assertCountEquals(0)
        button.performMouseInput { click() }
        compose.waitForIdle()
        compose.onNodeWithTag("source-0").assertExists()
        compose.onNodeWithTag("source-1").assertExists()
        compose.runOnIdle { assertEquals(listOf(first), clicks) }
        compose.onAllNodesWithTag("download-progress-ring", useUnmergedTree = true).assertCountEquals(1)
        compose.onRoot().performMouseInput { moveTo(center); exit() }
        compose.waitForIdle()
        compose.onNodeWithTag("source-0").assertExists()
    }
}
