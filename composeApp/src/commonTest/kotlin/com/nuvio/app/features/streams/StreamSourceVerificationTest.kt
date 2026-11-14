package com.nuvio.app.features.streams

import com.nuvio.app.features.p2p.buildTorrServerStreamUrl
import kotlin.test.*

class StreamSourceVerificationTest {
    private fun stream(name: String, size: Long? = null, width: Int = 1920, height: Int = 1080) =
        StreamItem(name = name, addonName = "BOAT", addonId = "plugin:boat", url = "https://example.invalid/video",
            verifiedMedia = size?.let { VerifiedStreamMedia(width, height, "h264", it) })

    @Test fun `size is primary even when a smaller source has higher resolution`() {
        val sources = listOf(stream("Small 4K [8.16 GB]", width = 3840), stream("Large 1080p [19.97 GB]"), stream("Largest 4K [20.48 GB]"), stream("Unknown HLS"))
        assertEquals(listOf("Largest 4K [20.48 GB]", "Large 1080p [19.97 GB]", "Small 4K [8.16 GB]", "Unknown HLS"), sources.sortedBySizeAndQuality().map { it.name })
    }

    @Test fun `measured file size overrides a stale provider title`() {
        val measured = stream("Source [100 GB]", size = 1024)
        val other = stream("Source [1 MB]")
        assertEquals(listOf(other, measured), listOf(measured, other).sortedBySizeAndQuality())
    }

    @Test fun `equal sizes use real dimensions then release quality`() {
        val sources = listOf(stream("WEB-DL", 100, 1920, 800), stream("BluRay", 100, 1920, 800), stream("4K", 100, 3840, 1600))
        assertEquals(listOf("4K", "BluRay", "WEB-DL"), sources.sortedBySizeAndQuality().map { it.name })
    }

    @Test fun `size parsing accepts decimal comma and all supported units`() {
        assertEquals(1610612736L, parseStreamSizeBytes("1,5 GiB"))
        assertEquals(262144L, parseStreamSizeBytes("256 KiB"))
        assertEquals(1099511627776L, parseStreamSizeBytes("1 TB"))
        assertNull(parseStreamSizeBytes("1080p"))
        assertNull(parseStreamSizeBytes("0 GB"))
    }

    @Test fun `same year does not verify unrelated movies or collections`() {
        val context = StreamVerificationContext("movie", "tt0068646", listOf("Baba", "The Godfather"), 1972)
        assertTrue(matchesVerifiedContent("The.Godfather.1972.2160p.BluRay.mkv", context))
        assertTrue(matchesVerifiedContent("Baba (1972) 1080p.mkv", context))
        assertFalse(matchesVerifiedContent("New Moomin 1972 complete series VHSRip.mkv", context))
        assertFalse(matchesVerifiedContent("Official IMDb Top 250 Movies Collection 6-17-2011.mkv", context))
        assertFalse(matchesVerifiedContent("The Godfather Part II (1974).mkv", context))
        assertFalse(matchesVerifiedContent("The Godfather (1972) sample.mkv", context))
    }

    @Test fun `a number inside the title is not the release year`() {
        val bladeRunner = StreamVerificationContext("movie", "tt1856101", listOf("Blade Runner 2049"), 2017)
        assertTrue(matchesVerifiedContent("Blade.Runner.2049.2017.2160p.UHD.BluRay.x265-TERMiNAL.mkv", bladeRunner))
        assertTrue(matchesVerifiedContent("Blade Runner 2049 (2017)/Blade.Runner.2049.2160p.UHD.BluRay.mkv", bladeRunner))
        assertFalse(matchesVerifiedContent("Blade.Runner.1982.Final.Cut.1080p.BluRay.mkv", bladeRunner))
        val war = StreamVerificationContext("movie", "tt8579674", listOf("1917"), 2019)
        assertTrue(matchesVerifiedContent("1917.2019.1080p.BluRay.x264.mkv", war))
        val odyssey = StreamVerificationContext("movie", "tt0062622", listOf("2001: A Space Odyssey"), 1968)
        assertTrue(matchesVerifiedContent("2001.A.Space.Odyssey.1968.2160p.mkv", odyssey))
        assertFalse(matchesVerifiedContent("2001.A.Space.Odyssey.Making.Of.2014.mkv", odyssey))
    }

    @Test fun `a name without a year is decided on the title and a different year is still rejected`() {
        val godfather = StreamVerificationContext("movie", "tt0068646", listOf("Baba", "The Godfather"), 1972)
        assertTrue(matchesVerifiedContent("The Godfather.mkv", godfather))
        assertFalse(matchesVerifiedContent("The Godfather.mkv", godfather, exactYear = true)) // Unverified rows need the stated year.
        // Names seen in the user's TorrServer log (The Dark Knight / The Odyssey).
        val darkKnight = StreamVerificationContext("movie", "tt0468569", listOf("The Dark Knight", "Kara Şövalye"), 2008)
        assertTrue(matchesVerifiedContent("The.Dark.Knight.2008.2160p.BluRay.REMUX.HEVC.DTS-HD.MA.5.1-FGT.mkv", darkKnight))
        assertTrue(matchesVerifiedContent("The.Dark.Knight.2008.72fps.2160p.DV8.1.TrueHd(WoodrowsPoo69).mkv", darkKnight))
        assertTrue(matchesVerifiedContent("The.Dark.Knight.IMAX.2160p.UHD.BluRay.mkv", darkKnight))
        assertFalse(matchesVerifiedContent("Темный рыцарь (2008) IMAX.mkv", darkKnight)) // Title not matched: not a year question.
        val theOdyssey = StreamVerificationContext("movie", "tt33764258", listOf("The Odyssey"), 2026)
        assertTrue(matchesVerifiedContent("The.Odyssey.2026.BDRemux.2160p.HDR.mkv", theOdyssey))
        assertFalse(matchesVerifiedContent("Odissea.2026.iTA-ENG.Bluray.2160p.HEVC.HDR.x265-CYBER.mkv", theOdyssey))
        assertFalse(matchesVerifiedContent("The.Odyssey.1997.Part.1.DVDRip.mkv", theOdyssey))
        // Remakes carry another year; regional release dates may differ by one year.
        val dune = StreamVerificationContext("movie", "tt1160419", listOf("Dune"), 2021)
        assertTrue(matchesVerifiedContent("Dune.2021.2160p.WEB-DL.mkv", dune))
        assertTrue(matchesVerifiedContent("Dune.2022.1080p.BluRay.mkv", dune))
        assertFalse(matchesVerifiedContent("Dune.2022.1080p.BluRay.mkv", dune, exactYear = true))
        assertFalse(matchesVerifiedContent("Dune.1984.1080p.BluRay.x264.mkv", dune))
        assertFalse(matchesVerifiedContent("Dune.Part.Two.2024.2160p.mkv", dune))
    }

    @Test fun `episode matching rejects another episode or a season pack filename`() {
        val context = StreamVerificationContext("series", "tt1234567", listOf("Example Show"), season = 2, episode = 3)
        assertTrue(matchesVerifiedContent("Example.Show.S02E03.1080p.mkv", context))
        assertFalse(matchesVerifiedContent("Example.Show.S02E04.1080p.mkv", context))
        assertFalse(matchesVerifiedContent("Example.Show.Season.2.Complete.mkv", context))
    }

    @Test fun `episode token delimited by underscores still matches exactly`() {
        // Name seen in the user's TorrServer log.
        val context = StreamVerificationContext("series", "tt7631058", listOf("Pán prstenů: Prsteny moci"), season = 3, episode = 1)
        assertTrue(matchesVerifiedContent("Pán prstenů_ Prsteny moci_S03E01_Marnûkh.mkv", context))
        assertFalse(matchesVerifiedContent("Pán prstenů_ Prsteny moci_S03E02_Marnûkh.mkv", context))
        assertFalse(matchesVerifiedContent("Pán prstenů_ Prsteny moci_S02E01_Marnûkh.mkv", context))
        assertFalse(matchesVerifiedContent("Pán prstenů_ Prsteny moci_S03E010_Marnûkh.mkv", context))
        assertFalse(matchesVerifiedContent("Pán prstenů_ Prsteny moci_XS03E01_Marnûkh.mkv", context))
        assertFalse(matchesVerifiedContent("Pán prstenů_ Prsteny moci_S03E01X_Marnûkh.mkv", context))
        assertTrue(matchesVerifiedContent("Pán prstenů_ Prsteny moci_3x01_Marnûkh.mkv", context))
        assertFalse(matchesVerifiedContent("Pán prstenů_ Prsteny moci_A3x01_Marnûkh.mkv", context))
    }

    @Test fun `a known title in another language verifies the same content`() {
        // Names seen in the user's TorrServer log; the other-language titles are as TMDB lists them.
        val darkKnight = StreamVerificationContext("movie", "tt0468569", listOf("The Dark Knight", "Kara Şövalye"), 2008,
            alternativeTitles = listOf("Тёмный рыцарь", "Il cavaliere oscuro", "Temný rytíř"))
        assertTrue(matchesVerifiedContent("Темный рыцарь (2008) IMAX.mkv", darkKnight)) // ё written as е
        assertTrue(matchesVerifiedContent("Temný.rytíř.2008.1080p.BluRay.CZ.mkv", darkKnight))
        assertTrue(matchesVerifiedContent("Temny.Rytir.2008.1080p.BluRay.CZ.mkv", darkKnight)) // Diacritics left out.
        assertTrue(matchesVerifiedContent("Il.Cavaliere.Oscuro.2008.iTA-ENG.1080p.mkv", darkKnight))
        assertTrue(matchesVerifiedContent("Kara.Sovalye.2008.1080p.mkv", darkKnight))
        assertFalse(matchesVerifiedContent("Темный рыцарь Возрождение легенды (2012).mkv", darkKnight))
        assertFalse(matchesVerifiedContent("Тёмный рыцарь (2008) sample.mkv", darkKnight))
        assertFalse(matchesVerifiedContent("Temnyy.Rytsar.2008.1080p.mkv", darkKnight)) // Transliteration is not matched.
        val theOdyssey = StreamVerificationContext("movie", "tt33764258", listOf("The Odyssey"), 2026,
            alternativeTitles = listOf("Odissea", "Одиссея"))
        assertTrue(matchesVerifiedContent("Odissea.2026.iTA-ENG.Bluray.2160p.HEVC.HDR.x265-CYBER.mkv", theOdyssey))
        assertTrue(matchesVerifiedContent("Одиссея.2026.WEB-DL.2160p.mkv", theOdyssey))
        assertFalse(matchesVerifiedContent("Odissea.1997.Parte.1.DVDRip.mkv", theOdyssey))
        val ringsOfPower = StreamVerificationContext("series", "tt7631058", listOf("The Lord of the Rings: The Rings of Power"),
            season = 1, episode = 3, alternativeTitles = listOf("Il Signore degli Anelli - Gli Anelli del Potere",
                "Властелин колец: Кольца власти", "Pán prstenů: Prsteny moci"))
        assertTrue(matchesVerifiedContent("Il.Signore.Degli.Anelli.Gli.Anelli.Del.Potere.S01E03.Adar.1080p.AMZN.WEBMux.ITA.ENG.DDP5.1.x264-BlackBit.mkv", ringsOfPower))
        assertFalse(matchesVerifiedContent("Il.Signore.Degli.Anelli.Gli.Anelli.Del.Potere.S01E04.1080p.mkv", ringsOfPower))
        assertTrue(matchesVerifiedContent("Властелин колец Кольца власти_S01E03_1080p.mkv", ringsOfPower))
        assertFalse(matchesVerifiedContent("Властелин колец Кольца власти_1_сезон_1080p_RHS_[scarfilm.org]", ringsOfPower))
        assertTrue(matchesVerifiedContent("Pan.Prstenu.Prsteny.Moci.S01E03.CZ.mkv", ringsOfPower))
        assertFalse(matchesVerifiedContent("Il.Signore.Degli.Anelli.Il.Ritorno.Del.Re.2003.mkv", ringsOfPower))
    }

    @Test fun `short or generic other-language titles cannot verify unrelated files`() {
        val movie = StreamVerificationContext("movie", "tt0000001", listOf("Example Movie"), 2015,
            alternativeTitles = listOf("Up", "M", "1917", "Love", "Дюна"))
        assertFalse(matchesVerifiedContent("Up.2015.1080p.mkv", movie)) // Fewer than four letters.
        assertFalse(matchesVerifiedContent("M.2015.1080p.mkv", movie))
        assertFalse(matchesVerifiedContent("1917.2015.1080p.mkv", movie)) // A bare number.
        assertFalse(matchesVerifiedContent("Crazy.Stupid.Love.2015.1080p.mkv", movie)) // One word inside another name.
        assertFalse(matchesVerifiedContent("Love.2016.1080p.mkv", movie)) // One word needs the exact year...
        assertFalse(matchesVerifiedContent("Love.1080p.mkv", movie)) // ...stated in the name.
        assertTrue(matchesVerifiedContent("Love.2015.1080p.mkv", movie))
        assertTrue(matchesVerifiedContent("Дюна.2015.1080p.mkv", movie))
        assertFalse(matchesVerifiedContent("Love.mkv", movie.copy(year = null)))
        val series = StreamVerificationContext("series", "tt0000002", listOf("Example Show"), season = 1, episode = 2,
            alternativeTitles = listOf("Robots", "Up"))
        assertFalse(matchesVerifiedContent("Love.Death.and.Robots.S01E02.1080p.mkv", series))
        assertFalse(matchesVerifiedContent("Up.S01E02.mkv", series))
        assertTrue(matchesVerifiedContent("Robots.S01E02.1080p.mkv", series))
        assertFalse(matchesVerifiedContent("Robots.S01E03.1080p.mkv", series))
        // Primary titles keep today's rule: a one-word title may sit anywhere, with a year off by one.
        val dune = StreamVerificationContext("movie", "tt1160419", listOf("Dune"), 2021)
        assertTrue(matchesVerifiedContent("[Group] Dune.2022.1080p.mkv", dune))
    }

    @Test fun `torrent stream URL carries only the added hash and selected file`() {
        val hash = "88c1c16feb6f3bd9f1c7861ed25a9e13411b5bbd"
        assertEquals("http://127.0.0.1:8091/stream?link=$hash&index=2&play", buildTorrServerStreamUrl("http://127.0.0.1:8091/", hash.uppercase(), 2))
        assertFailsWith<IllegalArgumentException> { buildTorrServerStreamUrl("http://localhost", "magnet:?xt=urn:btih:$hash&dn=Name%0A", 1) }
    }
}
