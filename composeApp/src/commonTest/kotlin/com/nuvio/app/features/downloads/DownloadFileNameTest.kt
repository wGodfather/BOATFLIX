package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DownloadFileNameTest {
    @Test fun turkishLettersAreKept() {
        assertEquals("Kara Şövalye", sanitizeDownloadFileName("Kara Şövalye"))
        assertEquals("Çağ İçinde Ölü Ğ ı", sanitizeDownloadFileName("  Çağ İçinde Ölü Ğ ı  "))
    }

    @Test fun otherScriptsAndPunctuationAreKept() {
        assertEquals("Amélie & Co. (2001) - 千と千尋 #1, 50% 'ok'!",
            sanitizeDownloadFileName("Amélie & Co. (2001) - 千と千尋 #1, 50% 'ok'!"))
    }

    @Test fun forbiddenCharactersAreReplaced() {
        assertEquals("Film_ Part 1_2 _Cut_ _x__y___z", sanitizeDownloadFileName("Film: Part 1/2 \"Cut\" <x>|y?*\\z"))
    }

    @Test fun controlCharactersAreReplaced() {
        assertEquals("Tab_New_Line_", sanitizeDownloadFileName("Tab\tNew\nLine\u0007"))
    }

    @Test fun trailingDotsAndSpacesAreDropped() {
        assertEquals("Movie", sanitizeDownloadFileName("Movie. . "))
        assertEquals("Mr. Robot", sanitizeDownloadFileName("Mr. Robot..."))
    }

    @Test fun emptyInputGetsAName() {
        assertEquals("download", sanitizeDownloadFileName(""))
        assertEquals("download", sanitizeDownloadFileName("   "))
        assertEquals("download", sanitizeDownloadFileName("..."))
    }

    @Test fun longNamesAreCutInCharacters() {
        assertEquals("a".repeat(92), sanitizeDownloadFileName("a".repeat(200)))
        // A cut that ends on a dot must not leave it trailing.
        assertEquals("a".repeat(91), sanitizeDownloadFileName("a".repeat(91) + ". tail"))
    }

    @Test fun longNamesStayWithinTheByteLimitOfLinuxAndAndroidFileSystems() {
        assertEquals("ş".repeat(90), sanitizeDownloadFileName("ş".repeat(200)))
        assertEquals("界".repeat(60), sanitizeDownloadFileName("界".repeat(200)))
        assertTrue(sanitizeDownloadFileName("界".repeat(200)).encodeToByteArray().size <= 180)
    }

    @Test fun surrogatePairsAreNeverSplit() {
        val emoji = "😀"
        assertEquals(emoji.repeat(45), sanitizeDownloadFileName(emoji.repeat(100)))
        val cut = sanitizeDownloadFileName("a".repeat(91) + emoji + "b")
        assertEquals("a".repeat(91) + emoji, cut)
    }

    @Test fun theSanitizedTitleIsRecognisedAsTheAppsOwnPartial() {
        val name = sanitizeDownloadFileName("Kara Şövalye: Yükseliş") + "_mh2x0k1e_5.mkv"
        assertEquals(name, downloadPartialBaseName("$name.part"))
    }
}
