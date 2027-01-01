package com.nuvio.app.features.player

import android.app.Application
import android.content.Intent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerIntentsTest {
    private val context = RuntimeEnvironment.getApplication()

    /** MX Player reads the names and values of the headers in turns. */
    @Test
    fun anExternalPlayerGetsHeadersInItsFormat() {
        ExternalPlayerPlatform.initialize(context)
        val result = ExternalPlayerPlatform.buildIntent(
            request = ExternalPlayerPlaybackRequest(
                sourceUrl = "https://example.com/film.mkv",
                title = "Film",
                sourceHeaders = linkedMapOf("Referer" to "https://example.com/", "User-Agent" to "Test: 1"),
            ),
            playerId = null,
        )
        val intent = assertIs<Intent>(assertIs<ExternalPlayerIntentResult.Success>(result).intent)
        assertEquals(
            listOf("Referer", "https://example.com/", "User-Agent", "Test: 1"),
            intent.getStringArrayExtra("headers")?.toList(),
        )
    }

    @Test
    fun theButtonsOfTheSmallWindowSkipTenSeconds() {
        val skipped = mutableListOf<Long>()
        PlayerPictureInPictureManager.registerSeekCallback { skipped += it }
        try {
            val receiver = PipRemoteActionReceiver()
            receiver.onReceive(context, Intent(PIP_ACTION_SEEK_BACK))
            receiver.onReceive(context, Intent(PIP_ACTION_SEEK_FORWARD))
            receiver.onReceive(context, Intent("something.else"))
        } finally {
            PlayerPictureInPictureManager.registerSeekCallback(null)
        }
        assertEquals(listOf(-10_000L, 10_000L), skipped)
    }

    /** A recreated activity starts the film where it was opened, so these changes must not recreate it. */
    @Test
    fun darkModeAndRemotesDoNotRestartTheFilm() {
        val manifest = listOf("../androidApp", "androidApp").map { File(it, "src/main/AndroidManifest.xml") }.first(File::isFile)
        val activities = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest)
            .getElementsByTagName("activity")
        assertTrue(activities.length >= 3)
        repeat(activities.length) { index ->
            val attributes = activities.item(index).attributes
            val handled = attributes.getNamedItem("android:configChanges").nodeValue.split('|').toSet()
            val missing = setOf("uiMode", "keyboard", "keyboardHidden", "navigation", "fontScale", "density") - handled
            assertEquals(emptySet(), missing, attributes.getNamedItem("android:name").nodeValue)
        }
    }
}
