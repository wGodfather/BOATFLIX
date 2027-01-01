package com.nuvio.app.features.addons

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h1200dp-mdpi")
class AddonLinkInstallDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val mayAnswer = CountDownLatch(1)
    private val executor = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var link by mutableStateOf<String?>(null)
    private var installs = 0

    @AfterTest
    fun stopServer() {
        mayAnswer.countDown()
        server.stop(0)
        executor.shutdownNow()
    }

    @Test
    fun theQuestionNamesTheAddonAndWhatItOffers() {
        mayAnswer.countDown()
        ask("""{"name":"Example Addon","resources":["stream"],"catalogs":[{"type":"movie","id":"top"}]}""")

        waitForText("Name: Example Addon")
        compose.onNodeWithText("Offers: catalogs, sources", substring = true).assertIsDisplayed()
        compose.onNodeWithText("127.0.0.1:${server.address.port}", substring = true).assertIsDisplayed()

        compose.onNodeWithText("Install").performClick()
        compose.runOnIdle { assertEquals(1, installs) }
    }

    @Test
    fun aSilentAddressCanBeCancelledAtOnce() {
        ask("{}")

        compose.onNodeWithText("Loading the addon's details", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Install this addon?").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, installs) }
    }

    @Test
    fun anAnswerThatIsNoAddonIsSaidSo() {
        mayAnswer.countDown()
        ask("<html></html>")

        waitForText("could not be loaded")
        compose.onNodeWithText("Install").assertIsDisplayed()
    }

    private fun ask(answer: String) {
        server.executor = executor
        server.createContext("/") { exchange ->
            mayAnswer.await(30, TimeUnit.SECONDS)
            val bytes = answer.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        link = "http://127.0.0.1:${server.address.port}/manifest.json"
        compose.setContent {
            NuvioTheme {
                AddonLinkInstallDialog(manifestUrl = link, onInstall = { installs++ }, onDismiss = { link = null })
            }
        }
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
}
