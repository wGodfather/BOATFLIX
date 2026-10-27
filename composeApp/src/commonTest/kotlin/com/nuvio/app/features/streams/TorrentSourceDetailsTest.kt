package com.nuvio.app.features.streams

import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.downloadSourceKey
import com.nuvio.app.features.p2p.TorrentSelectionFile
import kotlin.test.*

class TorrentSourceDetailsTest {
    private val gib = 1_073_741_824L
    private val episode = StreamEpisodeContext("Game of Thrones", 6, 7)
    private val stream = StreamItem(name = "Game.of.Thrones.S06 [25 GB]", infoHash = "a".repeat(40),
        fileIdx = 0, behaviorHints = StreamBehaviorHints(filename = "Game.of.Thrones.S06E01.mkv", videoSize = 25 * gib),
        addonId = "fixture", addonName = "Fixture")
    private val files = listOf(TorrentSelectionFile(0, "Season 6/Game.of.Thrones.S06E01.mkv", 24 * gib),
        TorrentSelectionFile(1, "Season 6/Game.of.Thrones.S06E07.mkv", gib), TorrentSelectionFile(2, "notes.txt", 128))

    @Test fun seasonTitleAndProviderSizeDoNotPretendToBeTheSelectedFile() {
        assertNull(knownTorrentSourceDetails(stream, episode, null))
        assertEquals("Game of Thrones — S06E07", episode.label)
        assertEquals(TorrentPackageKind.Season, torrentPackageKind(stream, null))
    }

    @Test fun metadataSeparatesTheEpisodeFromThePackDespiteStaleProviderHints() {
        val details = resolveTorrentSourceDetails(files, stream, episode)
        assertEquals(files[1].path, details.filename)
        assertEquals(1, details.fileIndex)
        assertEquals(gib, details.fileBytes)
        assertEquals(25 * gib + 128, details.packBytes)
        assertEquals(2, details.videoFileCount)
    }

    @Test fun anAbsentEpisodeIsNotReplacedWithTheLargestFile() {
        assertFails { resolveTorrentSourceDetails(files, stream, episode.copy(episode = 8)) }
    }

    @Test fun corruptOrOverflowingPackSizesAreUnknown() {
        val negative = files + TorrentSelectionFile(3, "unknown.txt", -1)
        assertNull(resolveTorrentSourceDetails(negative, stream, episode).packBytes)
        val overflow = files + TorrentSelectionFile(3, "oversized.txt", Long.MAX_VALUE)
        assertNull(resolveTorrentSourceDetails(overflow, stream, episode).packBytes)
    }

    @Test fun downloadFactsCannotLeakAcrossEpisodesOrSourcesOfTheSameSeries() {
        val saved = DownloadItem(id = "fixture", contentType = "series", parentMetaId = "got", parentMetaType = "series",
            videoId = "got:6:7", title = "Game of Thrones", seasonNumber = 6, episodeNumber = 7,
            streamTitle = stream.streamLabel, providerName = "Fixture", sourceUrl = "magnet:?xt=urn:btih:${stream.infoHash}",
            fileName = "got-S06E07.mkv", status = DownloadStatus.Downloading, createdAtEpochMs = 1, updatedAtEpochMs = 1,
            sourceKey = stream.downloadSourceKey(), selectedTorrentFilename = files[1].path,
            selectedTorrentFileIndex = 1, totalBytes = gib, torrentPackBytes = 25 * gib + 128)
        assertEquals(gib, knownTorrentSourceDetails(stream, episode, saved)?.fileBytes)
        assertNull(knownTorrentSourceDetails(stream, episode.copy(episode = 8), saved))
        assertNull(knownTorrentSourceDetails(stream.copy(infoHash = "b".repeat(40)), episode, saved))
        assertNull(knownTorrentSourceDetails(stream, episode, saved.copy(selectedTorrentFilename = null)))
    }

    @Test fun measuredSingleVideoOverridesASeasonLookingTitle() {
        val details = resolveTorrentSourceDetails(listOf(files[1]), stream, episode)
        assertEquals(TorrentPackageKind.SingleEpisode, torrentPackageKind(stream, details))
        assertEquals(TorrentPackageKind.MultipleSeasons,
            torrentPackageKind(stream.copy(name = "Game.Of.Thrones.S05-S08.4K"), null))
    }

    @Test fun resolvedFactsOfAnotherEpisodeAreNotUsed() {
        val details = resolveTorrentSourceDetails(files, stream, episode)
        assertNull(knownTorrentSourceDetails(stream.copy(torrentSourceDetails = details), episode.copy(episode = 8), null))
    }
}
