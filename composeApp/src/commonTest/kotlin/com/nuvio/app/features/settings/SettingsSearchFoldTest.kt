package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsSearchFoldTest {
    @Test
    fun dottedCapitalIMatchesPlainI() {
        assertTrue("İzlemeye devam".foldForSettingsSearch().contains("izleme".foldForSettingsSearch()))
    }

    @Test
    fun dotlessIAndCapitalIFoldToTheSameLetter() {
        assertEquals("isik", "IŞIK".foldForSettingsSearch())
        assertEquals("isik", "ışık".foldForSettingsSearch())
    }

    @Test
    fun turkishLettersMatchTheirAsciiSpelling() {
        assertEquals("altyazi cozunurluk ag", "Altyazı Çözünürlük Ağ".foldForSettingsSearch())
    }
}
