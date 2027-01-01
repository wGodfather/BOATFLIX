package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.PlayerControlsState
import com.nuvio.app.features.player.torrentServesOtherApps
import java.awt.GraphicsEnvironment
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeFalse

/** The panel has no test harness of its own; these checks keep the page and the app in step. */
class DesktopPanelPageTest {
    private fun page(name: String): String =
        DesktopPanelPageTest::class.java.getResourceAsStream("/player-ui/$name")!!.bufferedReader().use { it.readText() }

    private val script = page("controls.js")

    @Test fun `every element the script looks up is on the page once`() {
        val ids = Regex("""\bid="([^"]+)"""").findAll(page("controls.html")).map { it.groupValues[1] }.toList()
        assertEquals(emptyList(), ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.toList())
        val wanted = Regex("""getElementById\("([^"]+)"\)""").findAll(script).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet(), wanted - ids.toSet())
    }

    @Test fun `the script uses every text that is made only for it`() {
        // Compose asks the screen for its density before it loads a text.
        assumeFalse(GraphicsEnvironment.isHeadless())
        val labels = loadDesktopPanelTexts().labels
        assertTrue(labels.isNotEmpty())
        labels.forEach { (name, text) ->
            assertTrue("state.$name" in script, name)
            assertTrue(text.isNotBlank(), name)
        }
    }

    @Test fun `an audio choice is not sent under the name the bridge keeps to itself`() {
        assertFalse("send(\"selectAudioTrack\"" in script)
        assertEquals(3, Regex("""send\("chooseAudioTrack"""").findAll(script).count())
    }

    @Test fun `Space on the error panel is left to its focused button`() {
        val keyUp = script.substringAfter("document.addEventListener(\"keyup\"").substringBefore("document.addEventListener(\"keydown\"")
        val guard = keyUp.indexOf("if (playbackErrorText()) return;")
        assertTrue(guard >= 0 && guard < keyUp.indexOf("requestPlaybackState("))
    }

    @Test fun `the page gets the panel texts, the end time and the buffering text`() {
        val json = Json.parseToJsonElement(
            PlayerControlsState(endTimeLabel = "Bitiş 23:41").toControlsJson(
                isFullscreen = false,
                bufferingText = "Arabelleğe alınıyor… %45",
                panelLabels = mapOf("uiLanguage" to "tr-TR", "muteLabel" to "Sesi \"kapat\""),
            ),
        ).jsonObject
        fun text(name: String) = json.getValue(name).jsonPrimitive.content
        assertEquals("Bitiş 23:41", text("endTimeLabel"))
        assertEquals("Arabelleğe alınıyor… %45", text("bufferingText"))
        assertEquals("tr-TR", text("uiLanguage"))
        assertEquals("Sesi \"kapat\"", text("muteLabel"))
    }

    @Test fun `the buffering text names the progress and, unless hidden, the swarm`() {
        val texts = DesktopPanelTexts(buffering = "Arabelleğe alınıyor… %s", peers = "{seeds} seed · {peers} eş")
        val turkish = Locale.forLanguageTag("tr-TR")
        assertEquals(
            "Arabelleğe alınıyor… %45 · 2.3 MB/s · 9 seed · 48 eş",
            texts.bufferingText(0.45f, speed = "2.3 MB/s", seeds = 9, peerCount = 48, locale = turkish),
        )
        assertEquals("Arabelleğe alınıyor… %100", texts.bufferingText(1.7f, null, null, null, turkish))
        assertEquals("Arabelleğe alınıyor… 0%", texts.bufferingText(-1f, null, null, null, Locale.ENGLISH))
    }

    @Test fun `a desktop torrent can be handed to another player`() {
        assertTrue(torrentServesOtherApps)
    }
}
