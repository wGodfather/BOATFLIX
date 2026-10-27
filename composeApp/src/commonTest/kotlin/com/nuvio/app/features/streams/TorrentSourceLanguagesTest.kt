package com.nuvio.app.features.streams

import kotlin.test.*

class TorrentSourceLanguagesTest {
    private val none = emptyList<String>()
    private fun stream(name: String, title: String? = null) =
        StreamItem(name = name, title = title, infoHash = "a".repeat(40), addonId = "fixture", addonName = "Fixture")

    @Test fun aPlainEnglishWebDlIsNotAssumedToCarryAnyLanguage() {
        assertEquals(none to none, inferLanguagesFromTitle("The.Crown.S01.2160p.NF.WEB-DL.x265.10bit.HDR.DDP5.1-SiC[rartv]", null))
        assertEquals(none to none, inferLanguagesFromTitle("Game.of.Thrones.S06.2160p [25 GB]", "Game.of.Thrones.S06E01.mkv"))
    }

    @Test fun explicitLanguageListsAreReadInOrder() {
        val (audio, subtitles) = inferLanguagesFromTitle(
            "The Crown (2016) Season 1 S01 (1080p BluRay x265 HEVC 10bit AAC 5.1 English French German RZeroX)", null)
        assertEquals(listOf("eng", "fra", "deu"), audio)
        assertEquals(none, subtitles)
    }

    @Test fun aCyrillicReleaseNameMeansRussianAudio() {
        assertEquals(listOf("rus") to none, inferLanguagesFromTitle("Корона / The Crown [S01] (2016) BDRip 1080p | SDI Media", null))
    }

    @Test fun turkishDubAndSubtitleMarkersAreToldApart() {
        assertEquals(listOf("tur") to none, inferLanguagesFromTitle("The.Crown.S01.1080p.WEB-DL.TR.Dublaj", null))
        assertEquals(listOf("tur") to none, inferLanguagesFromTitle("The Crown S01 TRDUB 1080p", null))
        assertEquals(listOf("tur") to none, inferLanguagesFromTitle("The Crown S01 Türkçe Dublaj 1080p", null))
        assertEquals(listOf("tur") to none, inferLanguagesFromTitle("The Crown S01 Dublaj 1080p", null))
        assertEquals(none to listOf("tur"), inferLanguagesFromTitle("The Crown S01 TR Altyazı 1080p", null))
        assertEquals(none to listOf("tur"), inferLanguagesFromTitle("The.Crown.S01.1080p.TRSub", null))
        assertEquals(none to listOf("tur"), inferLanguagesFromTitle("The Crown S01 Turkish Sub 1080p", null))
        assertEquals(none to listOf("tur"), inferLanguagesFromTitle("The Crown S01 Türkçe Altyazılı 1080p", null))
        assertEquals(listOf("eng") to listOf("tur"),
            inferLanguagesFromTitle("The Crown S01 1080p", "The.Crown.S01E01.ENG.TR.Altyazi.mkv"))
    }

    @Test fun multiAudioReleasesAreMarkedAsMultipleAndBareTrIsIgnored() {
        assertEquals(listOf("mul") to none, inferLanguagesFromTitle("The.Crown.S01.MULTi.1080p.WEB-DL", null))
        assertEquals(listOf("mul") to none, inferLanguagesFromTitle("The Crown S01 Dual Audio 1080p", null))
        assertEquals(listOf("mul") to listOf("mul"), inferLanguagesFromTitle("The Crown S01 DUAL Multi-Subs 1080p", null))
        assertEquals(none to none, inferLanguagesFromTitle("The Crown S01 TR 1080p", null))
    }

    @Test fun threeLetterCodesCountOnlyInCapitalsAndFullNamesInAnyCase() {
        assertEquals(listOf("ita", "fra", "deu", "spa", "jpn", "kor", "hin") to none,
            inferLanguagesFromTitle("Movie.2020.ITA.FRE.GER.SPA.JPN.KOR.HIN.1080p", null))
        assertEquals(listOf("eng") to listOf("eng"), inferLanguagesFromTitle("Movie 2020 english ENG SUBS 1080p", null))
        assertEquals(none to none, inferLanguagesFromTitle("Por qué lloran los hombres 2020 1080p", null))
        assertEquals(none to none, inferLanguagesFromTitle("Engineering.Catastrophes.S01.1080p", null))
    }

    @Test fun codesAreNormalisedToIso6392T() {
        assertEquals("fra", normalizeLanguageCode("fre"))
        assertEquals("deu", normalizeLanguageCode("GER"))
        assertEquals("eng", normalizeLanguageCode("en"))
        assertEquals("und", normalizeLanguageCode(""))
        assertEquals("xho", normalizeLanguageCode("xho"))
    }

    @Test fun probedLanguagesOutrankTheTitleAndUndOnlyProbesFallBackToIt() {
        val titled = stream("The.Crown.S01.1080p.TR.Dublaj")
        val inferred = sourceLanguages(titled, null)
        assertEquals(SourceLanguages(listOf("tur"), none, LanguageSource.InferredFromTitle), inferred)
        val probed = titled.copy(verifiedMedia = VerifiedStreamMedia(1920, 1080, "hevc", audioLanguages = listOf("eng", "tur"), subtitleLanguages = listOf("tur")))
        assertEquals(SourceLanguages(listOf("eng", "tur"), listOf("tur"), LanguageSource.Probed), sourceLanguages(probed, null))
        val details = TorrentSourceDetails("f.mkv", 0, 1, 1, audioLanguages = listOf("deu"), languageSource = LanguageSource.Probed)
        assertEquals(SourceLanguages(listOf("deu"), none, LanguageSource.Probed), sourceLanguages(probed, details))
        val undOnly = titled.copy(verifiedMedia = VerifiedStreamMedia(1920, 1080, "hevc", audioLanguages = listOf("und")))
        assertEquals(LanguageSource.InferredFromTitle, sourceLanguages(undOnly, null)?.source)
        assertEquals(SourceLanguages(listOf("und"), none, LanguageSource.Probed),
            sourceLanguages(stream("The.Crown.S01.1080p", null).copy(verifiedMedia = undOnly.verifiedMedia), null))
        assertNull(sourceLanguages(stream("The.Crown.S01.1080p"), null))
    }
}
