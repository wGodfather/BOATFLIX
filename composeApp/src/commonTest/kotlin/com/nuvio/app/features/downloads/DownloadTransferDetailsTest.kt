package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlinx.serialization.json.Json
import kotlin.test.*

class DownloadTransferDetailsTest {
    private fun source(hash: String = "a".repeat(40), idx: Int = 6, addon: String = "boat") = StreamItem(
        name = "Reacher.S03 [9.7 GB] [43]", infoHash = hash, fileIdx = idx, addonId = addon, addonName = "BOAT",
        behaviorHints = StreamBehaviorHints(filename = "Reacher.S03E06.mkv"))
    private fun download() = DownloadItem("id", "series", "reacher", "series", "reacher:3:6", "Reacher",
        seasonNumber = 3, episodeNumber = 6, streamTitle = "Reacher.S03", providerName = "BOAT", providerAddonId = "boat",
        sourceUrl = "magnet:?xt=urn:btih:${"a".repeat(40)}", fileName = "reacher.mkv", status = DownloadStatus.Downloading,
        createdAtEpochMs = 1, updatedAtEpochMs = 1, p2pInfoHash = "a".repeat(40), p2pFileIdx = 6, p2pFilename = "Reacher.S03E06.mkv")

    @Test fun oneEpisodeDoesNotMarkEverySourceAsDownloading() {
        val item = download().copy(sourceKey = source().downloadSourceKey())
        assertTrue(item.matchesSource(source()))
        assertFalse(item.matchesSource(source(hash = "b".repeat(40))))
        assertFalse(item.matchesSource(source(idx = 7)))
        assertFalse(item.matchesSource(source(addon = "another")))
        assertTrue(item.matchesSource(source().copy(name = "Reacher.S03 [9.7 GB] [99]")))
    }
    @Test fun legacySourceUsesFileAndProviderIdentity() {
        val item = download()
        assertTrue(item.matchesSource(source()))
        assertFalse(item.matchesSource(source(hash = "b".repeat(40))))
        assertFalse(item.matchesSource(source(idx = 5)))
        assertFalse(item.matchesSource(source().copy(behaviorHints = StreamBehaviorHints(filename = "Reacher.S03E05.mkv"))))
    }
    @Test fun resumedOrRestartedBytesDoNotInventSpeed() {
        val rate = DownloadRateEstimator()
        assertNull(rate.sample(5_000_000, 10_000))
        assertEquals(1_000_000L, rate.sample(6_000_000, 11_000))
        assertEquals(0L, rate.sample(6_000_000, 12_000))
        assertNull(rate.sample(0, 13_000))
        assertEquals(1_000_000L, rate.sample(1_000_000, 14_000))
    }
    @Test fun unknownStoppedAndStaleTransfersHaveNoEta() {
        val item = download().copy(totalBytes = 10_000, downloadedBytes = 5_000, downloadSpeedBytesPerSecond = 1_000, speedUpdatedAtEpochMs = 10_000)
        assertEquals(5L, item.etaSeconds(item.currentSpeed(11_000)))
        assertNull(item.etaSeconds(item.currentSpeed(16_001)))
        assertNull(item.copy(totalBytes = null).etaSeconds(1_000))
        assertNull(item.copy(status = DownloadStatus.Paused).etaSeconds(1_000))
        assertNull(item.etaSeconds(0))
    }
    @Test fun stalledTransfersShowZeroWithoutReturningToTheInitialMeasurementPhase() {
        val item = download().copy(totalBytes = 10_000, downloadedBytes = 5_000,
            downloadSpeedBytesPerSecond = 1_000, speedUpdatedAtEpochMs = 10_000)
        assertEquals(1_000L, item.currentSpeed(15_000))
        assertEquals(0L, item.currentSpeed(15_001))
        assertNull(item.etaSeconds(item.currentSpeed(15_001)))
        assertNull(item.copy(status = DownloadStatus.Paused).currentSpeed(16_000))
        assertNull(item.currentSpeed(9_999))
    }
    @Test fun sourceAndSelectedFileSurviveSerializationButSpeedDoesNot() {
        val item = download().copy(sourceKey = source().downloadSourceKey(), selectedTorrentFilename = "Reacher.S03E06.mkv",
            torrentPackBytes = 80_000_000, downloadSpeedBytesPerSecond = 1_000, speedUpdatedAtEpochMs = 10_000)
        val restored = Json.decodeFromString<DownloadItem>(Json.encodeToString(DownloadItem.serializer(), item))
        assertTrue(restored.matchesSource(source()))
        assertEquals(item.selectedTorrentFilename, restored.selectedTorrentFilename)
        assertNull(restored.downloadSpeedBytesPerSecond)
    }
}
