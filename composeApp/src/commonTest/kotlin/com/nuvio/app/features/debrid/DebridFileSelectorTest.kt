package com.nuvio.app.features.debrid

import com.nuvio.app.features.streams.StreamClientResolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DebridFileSelectorTest {
    @Test
    fun `Torbox selector prefers exact file id`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 1, name = "small.mkv", size = 1),
            TorboxTorrentFileDto(id = 8, name = "target.mkv", size = 2),
        )

        val selected = TorboxFileSelector().selectFile(
            files = files,
            resolve = resolve(fileIdx = 8),
            season = null,
            episode = null,
        )

        assertEquals(8, selected?.id)
    }

    @Test
    fun `Torbox selector prefers filename match before provider file id`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 0, name = "Request High Bitrate Stuff in Here.txt", size = 1),
            TorboxTorrentFileDto(
                id = 85,
                name = "The Office US S01-S09/The.Office.US.S01E01.Pilot.1080p.BluRay.Remux.mkv",
                size = 5_303_936_915,
            ),
            TorboxTorrentFileDto(
                id = 1,
                name = "The Office US S01-S09/The.Office.US.S08E13.Jury.Duty.1080p.BluRay.Remux.mkv",
                size = 5_859_312_140,
            ),
        )

        val selected = TorboxFileSelector().selectFile(
            files = files,
            resolve = resolve(
                fileIdx = 1,
                season = 1,
                episode = 1,
                filename = "The.Office.US.S01E01.Pilot.1080p.BluRay.Remux.mkv",
            ),
            season = 1,
            episode = 1,
        )

        assertEquals(85, selected?.id)
    }

    @Test
    fun `Torbox selector treats fileIdx as source list index before provider file id`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 0, name = "Request High Bitrate Stuff in Here.txt", size = 1),
            TorboxTorrentFileDto(id = 85, name = "Show.S01E01.mkv", size = 500),
            TorboxTorrentFileDto(id = 1, name = "Show.S08E13.mkv", size = 900),
        )

        val selected = TorboxFileSelector().selectFile(
            files = files,
            resolve = resolve(fileIdx = 1),
            season = null,
            episode = null,
        )

        assertEquals(85, selected?.id)
    }

    @Test
    fun `Torbox selector uses episode pattern before broad title`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 1, name = "The.Office.US.S08E13.Jury.Duty.mkv", size = 900),
            TorboxTorrentFileDto(id = 85, name = "The.Office.US.S01E01.Pilot.mkv", size = 500),
        )

        val selected = TorboxFileSelector().selectFile(
            files = files,
            resolve = resolve(
                season = 1,
                episode = 1,
                title = "The Office",
            ),
            season = 1,
            episode = 1,
        )

        assertEquals(85, selected?.id)
    }

    @Test
    fun `Torbox selector falls back to largest playable video`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 1, name = "sample.txt", size = 999),
            TorboxTorrentFileDto(id = 2, name = "episode.mkv", size = 200),
            TorboxTorrentFileDto(id = 3, name = "episode-1080p.mp4", size = 500),
        )

        val selected = TorboxFileSelector().selectFile(
            files = files,
            resolve = resolve(),
            season = null,
            episode = null,
        )

        assertEquals(3, selected?.id)
    }

    @Test
    fun `Real-Debrid selector matches episode pattern before largest file`() {
        val files = listOf(
            RealDebridTorrentFileDto(id = 1, path = "/Show.S01E01.mkv", bytes = 1_000),
            RealDebridTorrentFileDto(id = 2, path = "/Show.S01E02.mkv", bytes = 2_000),
        )

        val selected = RealDebridFileSelector().selectFile(
            files = files,
            resolve = resolve(season = 1, episode = 1),
            season = null,
            episode = null,
        )

        assertEquals(1, selected?.id)
    }

    @Test
    fun `Premiumize direct download selector ignores non-video and matches episode`() {
        val files = listOf(
            PremiumizeDirectDownloadFileDto(path = "Show/Readme.txt", size = 9_000, link = "https://pm/readme"),
            PremiumizeDirectDownloadFileDto(path = "Show/Show.S01E02.mkv", size = 2_000, link = "https://pm/e02"),
            PremiumizeDirectDownloadFileDto(path = "Show/Show.S01E01.mkv", size = 1_000, link = "https://pm/e01"),
        )

        val selected = PremiumizeDirectDownloadFileSelector().selectFile(
            files = files,
            resolve = resolve(season = 1, episode = 1),
            season = null,
            episode = null,
        )

        assertEquals("Show/Show.S01E01.mkv", selected?.path)
    }

    @Test
    fun `Premiumize direct download selector falls back to largest playable file`() {
        val files = listOf(
            PremiumizeDirectDownloadFileDto(path = "small.mp4", size = 1_000, link = "https://pm/small"),
            PremiumizeDirectDownloadFileDto(path = "large.mkv", size = 3_000, link = "https://pm/large"),
            PremiumizeDirectDownloadFileDto(path = "large-without-link.mkv", size = 9_000, link = null),
        )

        val selected = PremiumizeDirectDownloadFileSelector().selectFile(
            files = files,
            resolve = resolve(),
            season = null,
            episode = null,
        )

        assertEquals("large.mkv", selected?.path)
    }

    @Test
    fun `an episode is read from the file and its folder`() {
        val pack = (1..10).map { number ->
            val name = "Show/Season 1/${number.toString().padStart(2, '0')} - Title.mkv"
            PremiumizeDirectDownloadFileDto(path = name, size = 1_000L * number, link = "https://pm/$number")
        }
        fun selected(episode: Int, season: Int = 1) = PremiumizeDirectDownloadFileSelector()
            .selectFile(files = pack, resolve = resolve(), season = season, episode = episode)?.link

        assertEquals("https://pm/3", selected(3))
        // Not in the pack: nothing, never the largest file.
        assertNull(selected(11))
        assertNull(selected(3, season = 2))
    }

    @Test
    fun `an episode number is not part of a longer one`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 1, name = "Show/Show.1x10.mkv", size = 1),
            TorboxTorrentFileDto(id = 2, name = "Show/Show.S01E100.mkv", size = 1),
            TorboxTorrentFileDto(id = 3, name = "Show/Show.1x1.mkv", size = 1),
        )
        fun selected(episode: Int) = TorboxFileSelector().selectFile(files, resolve(), season = 1, episode = episode)?.id

        assertEquals(3, selected(1))
        assertEquals(1, selected(10))
        assertNull(selected(5))
    }

    @Test
    fun `of several versions of an episode the named one is chosen`() {
        val files = listOf(
            TorboxTorrentFileDto(id = 1, name = "Show/a/Show.S01E02.720p.mkv", size = 1),
            TorboxTorrentFileDto(id = 2, name = "Show/b/Show.S01E02.1080p.mkv", size = 2),
        )
        fun selected(filename: String?) = TorboxFileSelector()
            .selectFile(files, resolve(filename = filename), season = 1, episode = 2)?.id

        assertEquals(2, selected("Show.S01E02.1080p.mkv"))
        assertEquals(1, selected(null))
        assertEquals(1, selected("Show.S01E03.mkv")) // A stale name cannot change the episode.
    }

    @Test
    fun `a video without an extension still counts`() {
        val files = listOf(TorboxTorrentFileDto(id = 4, name = "Show.S01E02", mimeType = "video/x-matroska", size = 1))
        assertEquals(4, TorboxFileSelector().selectFile(files, resolve(), season = 1, episode = 2)?.id)
    }

    @Test
    fun `a short or non-Latin file name does not match every source name`() {
        val files = listOf(
            PremiumizeDirectDownloadFileDto(path = "1.mkv", size = 1, link = "https://pm/1"),
            PremiumizeDirectDownloadFileDto(path = "Фильм.mkv", size = 2, link = "https://pm/2"),
            PremiumizeDirectDownloadFileDto(path = "Movie.2021.1080p.mkv", size = 3, link = "https://pm/3"),
        )
        val selected = PremiumizeDirectDownloadFileSelector()
            .selectFile(files, resolve(filename = "Movie.2021.1080p.GRP.mkv"), season = null, episode = null)
        assertEquals("https://pm/3", selected?.link)
    }

    private fun resolve(
        fileIdx: Int? = null,
        season: Int? = null,
        episode: Int? = null,
        filename: String? = null,
        title: String? = null,
    ): StreamClientResolve =
        StreamClientResolve(
            type = "debrid",
            service = DebridProviders.TORBOX_ID,
            isCached = true,
            infoHash = "hash",
            fileIdx = fileIdx,
            filename = filename,
            title = title,
            season = season,
            episode = episode,
        )
}
