package com.nuvio.app.features.downloads

import com.nuvio.app.features.p2p.TorrentSelectionFile
import kotlin.test.Test
import kotlin.test.assertEquals

class SeasonDownloadPlanTest {
    private val hash = "a".repeat(40)

    private fun episode(number: Int, season: Int = 2, status: DownloadStatus = DownloadStatus.Downloading, fileIndex: Int? = null) =
        DownloadItem(
            id = "s${season}e$number", contentType = "series", parentMetaId = "suits", parentMetaType = "series",
            videoId = "suits:$season:$number", title = "Suits", seasonNumber = season, episodeNumber = number,
            streamTitle = "Suits.S02.1080p", providerName = "BOAT", sourceUrl = "magnet:?xt=urn:btih:$hash",
            fileName = "Suits S02E0$number.mkv", status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1,
            p2pInfoHash = hash, selectedTorrentFileIndex = fileIndex,
        )

    private val pack = listOf(
        TorrentSelectionFile(0, "Suits.S02/README.txt", 9_000),
        TorrentSelectionFile(4, "Suits.S02/Suits.S02E01.1080p.mkv", 100),
        TorrentSelectionFile(2, "Suits.S02/Suits.S02E02.1080p.mkv", 200),
        TorrentSelectionFile(7, "Suits.S02/Suits.S02E03.1080p.mkv", 300),
        TorrentSelectionFile(9, "Suits.S02/Suits.S02E03.sample.mkv", 5),
        TorrentSelectionFile(1, "Suits.S02/Suits.S02E04.1080p.mkv", 400),
    )

    private val season = (1..6).map { SeasonEpisodeInfo("suits:2:$it", it, "Episode $it", "https://example.invalid/$it.jpg") }

    @Test fun theOtherEpisodesOfTheSeasonAreFoundWithTheirOwnFiles() {
        val source = episode(2, fileIndex = 2)
        val plan = planSeasonDownload(source, pack, season, existing = listOf(source))
        assertEquals(listOf(1, 3, 4), plan.map { it.episodeNumber }, "episodes 5 and 6 are not in the torrent")
        assertEquals(listOf(4, 7, 1), plan.map { it.fileIndex }, "the original torrent index, not the list position")
        assertEquals(listOf(100L, 300L, 400L), plan.map { it.fileBytes })
        val third = plan[1]
        assertEquals("suits:2:3", third.videoId)
        assertEquals("Episode 3", third.episodeTitle)
        assertEquals("https://example.invalid/3.jpg", third.episodeThumbnail)
        assertEquals("Suits.S02/Suits.S02E03.1080p.mkv", third.filePath)
    }

    @Test fun episodesThatAlreadyHaveADownloadAreLeftOut() {
        val source = episode(2, fileIndex = 2)
        val existing = listOf(
            source,
            episode(1, status = DownloadStatus.Completed),
            episode(3, status = DownloadStatus.Queued),
            // Another season and another series do not count.
            episode(4, season = 1),
            episode(4).copy(parentMetaId = "other"),
        )
        assertEquals(listOf(4), planSeasonDownload(source, pack, season, existing).map { it.episodeNumber })
    }

    @Test fun onlyTheSeasonOfTheSourceIsPlanned() {
        val twoSeasons = pack + listOf(
            TorrentSelectionFile(20, "Suits.S01/Suits.S01E01.mkv", 700),
            TorrentSelectionFile(21, "Suits.S01/Suits.S01E05.mkv", 800),
        )
        val source = episode(2, fileIndex = 2)
        val plan = planSeasonDownload(source, twoSeasons, season, listOf(source))
        assertEquals(listOf(4, 7, 1), plan.map { it.fileIndex })
    }

    @Test fun anEpisodeWithSeveralFilesOrACombinedFileIsNotGuessed() {
        val files = listOf(
            TorrentSelectionFile(0, "Suits.S02E01.1080p.mkv", 100),
            TorrentSelectionFile(1, "Suits.S02E02.1080p.mkv", 200),
            // Two copies of episode 3, and episodes 4 and 5 in one file.
            TorrentSelectionFile(2, "Suits.S02E03.1080p.mkv", 300),
            TorrentSelectionFile(3, "Suits.S02E03.720p.mkv", 150),
            TorrentSelectionFile(4, "Suits.S02E04E05.1080p.mkv", 900),
        )
        val source = episode(1, fileIndex = 0)
        assertEquals(listOf(2), planSeasonDownload(source, files, season, listOf(source)).map { it.episodeNumber })
    }

    @Test fun aSingleVideoTorrentHasNoSeasonToOffer() {
        val single = listOf(
            TorrentSelectionFile(0, "Suits.S02E02.1080p.mkv", 200),
            TorrentSelectionFile(1, "Suits.S02E02.sample.mkv", 5),
            TorrentSelectionFile(2, "info.nfo", 1),
        )
        val source = episode(2, fileIndex = 0)
        assertEquals(emptyList(), planSeasonDownload(source, single, season, listOf(source)))
        // Unnamed files are never matched by position either.
        val unnamed = listOf(TorrentSelectionFile(0, "video1.mkv", 200), TorrentSelectionFile(1, "video2.mkv", 300))
        assertEquals(emptyList(), planSeasonDownload(source, unnamed, season, listOf(source)))
    }

    @Test fun theFileOfTheSourceIsNeverQueuedAgain() {
        // The series details number this episode differently from the file the source picked.
        val source = episode(9, fileIndex = 2)
        val plan = planSeasonDownload(source, pack, season, listOf(source))
        assertEquals(listOf(1, 3, 4), plan.map { it.episodeNumber })
    }

    @Test fun moviesAndDirectDownloadsHaveNoSeason() {
        val movie = episode(2).copy(seasonNumber = null, episodeNumber = null)
        assertEquals(emptyList(), planSeasonDownload(movie, pack, season, emptyList()))
        val direct = episode(2).copy(sourceUrl = "https://example.invalid/e2.mkv", p2pInfoHash = null)
        assertEquals(emptyList(), planSeasonDownload(direct, pack, season, emptyList()))
    }

    @Test fun episodesListedTwiceAreQueuedOnceInEpisodeOrder() {
        val source = episode(2, fileIndex = 2)
        val shuffled = (season + season).shuffled(kotlin.random.Random(7))
        assertEquals(listOf(1, 3, 4), planSeasonDownload(source, pack, shuffled, listOf(source)).map { it.episodeNumber })
    }
}
