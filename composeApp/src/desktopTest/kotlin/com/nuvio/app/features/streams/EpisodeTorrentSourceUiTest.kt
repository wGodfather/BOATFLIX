package com.nuvio.app.features.streams

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.p2p.TorrentSelectionFile
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EpisodeTorrentSourceUiTest {
    @get:Rule val compose = createComposeRule()
    private val gib = 1_073_741_824L
    private val source = StreamItem(name = "Game.of.Thrones.S06.2160p [25 GB]", infoHash = "a".repeat(40),
        fileIdx = 0, addonName = "Fixture", addonId = "fixture",
        behaviorHints = StreamBehaviorHints(filename = "Game.of.Thrones.S06E01.mkv", videoSize = 25 * gib))

    @Test fun fileLookupIsExplicitAndDisplaysTheRealEpisodeAndPackSizesAtBothWidths() {
        val requests = AtomicInteger()
        val plays = AtomicInteger()
        val width = mutableStateOf(900.dp)
        val filename = "Season 6/Game.of.Thrones.S06E07.mkv"
        val resolver = TorrentDetailsResolver { stream, context ->
            requests.incrementAndGet()
            resolveTorrentSourceDetails(listOf(
                TorrentSelectionFile(0, "Season 6/Game.of.Thrones.S06E01.mkv", 24 * gib),
                TorrentSelectionFile(1, filename, gib)), stream, context)
        }
        compose.setContent { NuvioTheme {
            CompositionLocalProvider(LocalStreamEpisodeContext provides StreamEpisodeContext("Game of Thrones", 6, 7),
                LocalTorrentDetailsResolver provides resolver) {
                Box(Modifier.width(width.value).background(MaterialTheme.colorScheme.background).testTag("episode-source-preview")) {
                    StreamCard(source, true, false, true, false, StreamBadgePlacement.BOTTOM,
                        onClick = { plays.incrementAndGet() }, modifier = Modifier.testTag("episode-source-card"))
                }
            }
        } }
        compose.waitForIdle()
        assertEquals(0, requests.get(), "Rendering must not contact torrent peers")
        fact("source-selected-episode").assertTextEquals("Game of Thrones — S06E07")
        fact("source-torrent-name").assertTextEquals(source.streamLabel)
        fact("source-file-details").assertDoesNotExist()
        val bounds = compose.onNodeWithTag("episode-source-card").getUnclippedBoundsInRoot()
        assertTrue(bounds.bottom - bounds.top < 180.dp,
            "A collapsed desktop source must stay compact")
        capture("episode-source-desktop-collapsed.png")
        compose.runOnIdle { width.value = 360.dp }
        compose.waitForIdle()
        capture("episode-source-mobile-collapsed.png")
        compose.runOnIdle { width.value = 900.dp }
        compose.onNodeWithTag("source-file-lookup", useUnmergedTree = true).performClick()
        compose.waitUntil(5000) { requests.get() == 1 }
        compose.waitForIdle()
        fact("source-selected-file").assertTextEquals(filename)
        fact("source-size-summary").assertTextContains("1.0 GB", substring = true)
            .assertTextContains(" | ", substring = true).assertTextContains("25.0 GB", substring = true)
        assertEquals(0, plays.get(), "File lookup must not bubble into playback")
        capture("episode-source-desktop.png")
        compose.runOnIdle { width.value = 360.dp }
        compose.waitForIdle()
        fact("source-selected-file").assertIsDisplayed()
        fact("source-size-summary").assertIsDisplayed()
        capture("episode-source-mobile-width.png")
        fact("source-file-lookup").performClick()
        compose.waitForIdle()
        fact("source-file-details").assertDoesNotExist()
        fact("source-file-lookup").performClick()
        compose.waitForIdle()
        fact("source-selected-file").assertTextEquals(filename)
        assertEquals(1, requests.get(), "Reopening cached details must not contact torrent peers again")
        assertEquals(0, plays.get())
    }

    @Test fun failedMetadataNeverTurnsTheProviderSizeOrHintIntoConfirmedFacts() {
        compose.setContent { NuvioTheme {
            CompositionLocalProvider(LocalStreamEpisodeContext provides StreamEpisodeContext("Game of Thrones", 6, 7),
                LocalTorrentDetailsResolver provides TorrentDetailsResolver { _, _ -> error("Fixture unavailable") }) {
                StreamCard(source, true, false, true, false, StreamBadgePlacement.BOTTOM, onClick = {})
            }
        } }
        compose.onNodeWithTag("source-file-lookup", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("source-file-lookup-error", useUnmergedTree = true).assertExists()
        fact("source-selected-file").assertDoesNotExist()
        fact("source-size-summary").assertDoesNotExist()
        fact("source-provider-size").assertTextContains("25.0 GB", substring = true)
    }

    @Test fun alreadyKnownDetailsStayCollapsedAndOpenWithoutNetworkOrPlayback() {
        val requests = AtomicInteger()
        val plays = AtomicInteger()
        val known = source.copy(torrentSourceDetails = TorrentSourceDetails("Season 6/Game.of.Thrones.S06E07.mkv",
            1, gib, 25 * gib, 10, 6, 7, audioLanguages = listOf("eng", "xho"), subtitleLanguages = listOf("tur"),
            languageSource = LanguageSource.Probed))
        compose.setContent { NuvioTheme {
            CompositionLocalProvider(LocalStreamEpisodeContext provides StreamEpisodeContext("Game of Thrones", 6, 7),
                LocalTorrentDetailsResolver provides TorrentDetailsResolver { _, _ ->
                    requests.incrementAndGet(); error("Known details must not need a lookup")
                }) {
                StreamCard(known, true, false, true, false, StreamBadgePlacement.BOTTOM, onClick = { plays.incrementAndGet() })
            }
        } }
        fact("source-file-details").assertDoesNotExist()
        fact("source-file-lookup").performClick()
        compose.waitForIdle()
        fact("source-selected-file").assertTextEquals(known.torrentSourceDetails!!.filename)
        fact("source-size-summary").assertTextContains("1.0 GB", substring = true)
        // Probed languages are listed with the file facts: a known code by its name (locale-dependent, so only
        // its separator is asserted), an unknown code by its upper-cased tag, and no "(from title)" hint.
        fact("source-languages").assertTextContains(", XHO", substring = true)
            .assertTextContains(" · ", substring = true)
        assertFalse(fact("source-languages").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            .joinToString { it.text }.contains("("), "Probed languages must not carry the inferred-from-title hint")
        assertEquals(0, requests.get())
        assertEquals(0, plays.get())
    }

    private fun fact(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun capture(name: String) {
        val bitmap = compose.onNodeWithTag("episode-source-preview", useUnmergedTree = true).captureToImage()
        val directory = File("build/episode-source-qa").apply { mkdirs() }
        org.jetbrains.skia.Image.makeFromBitmap(bitmap.asSkiaBitmap()).use { image ->
            image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use { File(directory, name).writeBytes(it.bytes) }
        }
    }
}
