package com.nuvio.app.features.streams

import kotlin.test.*

class StreamLabelParsingTest {
    private fun labelled(name: String, filename: String? = null) =
        StreamItem(name = name, addonName = "Example", addonId = "addon:example", url = "https://example.invalid/video",
            behaviorHints = StreamBehaviorHints(filename = filename))

    @Test fun `a resolution written with p wins over 4K and UHD words`() {
        assertEquals(1920, labelResolutionWidth("Movie.2019.1080p.UHD.BluRay.x265"))
        assertEquals(1920, labelResolutionWidth("Movie.4K.Remastered.1080p.BluRay"))
        assertEquals(1280, labelResolutionWidth("Movie 720p 4K HDR"))
        assertEquals(3840, labelResolutionWidth("Movie 2160p UHD BluRay"))
        // Several written-out resolutions: the highest one.
        assertEquals(3840, labelResolutionWidth("Movie 2160p (also in 1080p)"))
        assertEquals(1920, labelResolutionWidth("Movie_1080P_x264"))
        assertEquals(listOf(7680, 3840, 2560, 1920, 1280, 1024, 854),
            listOf("4320p", "2160p", "1440p", "1080p", "720p", "576p", "480p").map { labelResolutionWidth("Movie $it x264") })
    }

    @Test fun `without a written-out resolution the words and bare numbers decide`() {
        assertEquals(listOf(7680, 3840, 3840, 2560, 1920, 854, 0),
            listOf("8K", "4K HDR", "UHD", "QHD", "FHD", "SD", "x264").map { labelResolutionWidth("Movie $it") })
        assertEquals(1920, labelResolutionWidth("Movie 1080 x264"))
        // A bare number is not a written-out resolution: it does not overrule the word.
        assertEquals(3840, labelResolutionWidth("Movie 4K HDR 720 MB"))
    }

    @Test fun `bare HD is a resolution only as a word of its own`() {
        assertEquals(1280, labelResolutionWidth("Movie (2019) HD"))
        assertEquals(1280, labelResolutionWidth("Movie.HD.x264"))
        listOf(
            "Movie.DTS-HD.MA.5.1", "Movie DTS HD", "Movie.HD.MA.5.1", "Movie HD-Audio", // audio formats
            "Movie.TrueHD.7.1", "Movie True-HD Atmos",
            "Movie.HDR.x265", "Movie.HDR10.x265", "Movie.HDTV.x264", "Movie.HDRip", // one token, not "HD"
            "Movie HD-Rip", "Movie HD-TS", "Movie.HDCAM", // release types
        ).forEach { label -> assertEquals(0, labelResolutionWidth(label), label) }
        assertEquals(1920, labelResolutionWidth("Movie.1080p.BluRay.DTS-HD.MA.5.1"))
    }

    @Test fun `a source reads its resolution from its labels unless it was measured`() {
        assertEquals(1920, labelled("Source", filename = "Movie.2019.1080p.UHD.BluRay.mkv").displayResolution())
        assertEquals(0, labelled("Movie DTS-HD MA").displayResolution())
        val measured = labelled("Movie 2160p").copy(verifiedMedia = VerifiedStreamMedia(1920, 800, "h264"))
        assertEquals(1920, measured.displayResolution())
    }

    @Test fun `release quality ranks the source and a cam release is below unknown`() {
        assertEquals(listOf(6, 5, 4, 3, 2, 2, 1, 0), listOf(
            "Movie.2160p.BluRay.REMUX", "Movie.1080p.BluRay.x264", "Movie.1080p.WEB-DL", "Movie.1080p.WEBRip",
            "Movie.720p.HDTV", "Movie.HDRip", "Movie.DVDRip", "Movie.1080p.x264",
        ).map(::labelQualityRank))
        assertTrue(CAM_RELEASE_QUALITY_RANK < 0)
        assertEquals(CAM_RELEASE_QUALITY_RANK, labelled("Movie 2024 1080p", filename = "Movie.2024.HDCAM.x264.mkv").displayQualityRank())
    }

    @Test fun `words that only name a cam release always make one`() {
        listOf(
            "Movie.2024.HDCAM.x264", "Movie 2024 CAMRip", "Movie 2024 HQCAM", "Movie.2024.TELESYNC.x264",
            "Movie.2024.HDTS.x264", "Movie.2024.TSRip", "Movie.2024.1080p.HDTC", "Movie.2024.DVDSCR.XviD",
            // Also next to a real source: the picture is still the recording.
            "Movie.2024.1080p.HDTS.WEB-DL.Audio",
        ).forEach { label -> assertEquals(CAM_RELEASE_QUALITY_RANK, labelQualityRank(label), label) }
    }

    @Test fun `CAM TS TC and SCR count as capital tokens of their own`() {
        listOf(
            "Movie.2024.CAM.x264", "Movie 2024 TS x264", "Movie.2024.TS.x264-GRP", "Movie.2024.720p.TC.x264",
            "Movie.2024.SCR.XviD", "Movie.2024.HD-TS.x264", "Movie 2024 HD-CAM", "Movie 2024 Screener",
            "Movie.2024.TELECINE.x264",
        ).forEach { label -> assertEquals(CAM_RELEASE_QUALITY_RANK, labelQualityRank(label), label) }
        listOf(
            "Cats.2019.1080p.x264", // "ts" inside a word
            "Movie.2019.1080p.DTS.x264",
            "It's a Wonderful Life 1946 1080p",
            "movie.2019.ts.x264", // lower case is not trusted for the two-letter forms
            "Movie.2019.1080p.x264.ts", // the transport stream file extension
            "MOVIE.2019.1080P.X264.TS",
            "Movie.2019.1080i.MPEG-TS",
        ).forEach { label -> assertEquals(0, labelQualityRank(label), label) }
        // A file name ends where the next label begins.
        assertEquals(0, labelled("Movie 1080p", filename = "Movie.2019.1080p.x264.TS").displayQualityRank())
    }

    @Test fun `a short cam form next to a real source is not a cam release`() {
        assertEquals(4, labelQualityRank("Cam.2018.1080p.NF.WEB-DL")) // a title called "Cam"
        assertEquals(4, labelQualityRank("CAM.2018.1080P.NF.WEB-DL"))
        assertEquals(4, labelQualityRank("Movie 2024 1080p WEB-DL (no CAM, no TS)"))
        assertEquals(4, labelQualityRank("Filme.2020.1080p.Telecine.WEB-DL")) // a channel name here
        assertEquals(5, labelQualityRank("Movie.2019.TC.1080p.BluRay"))
    }
}
