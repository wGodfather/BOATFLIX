package com.nuvio.app.features.streams

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowExceptionHandler
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.downloads.downloadSourceKey
import com.nuvio.app.features.downloads.DownloadSourceSlotWidth
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.GraphicsEnvironment
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import org.junit.Test
import org.junit.Assume.assumeTrue
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Exercises the real Swing/Skia popup lifecycle, which the offscreen scene test cannot cover. */
@OptIn(ExperimentalComposeUiApi::class, ComposeToolingApi::class)
class StreamDownloadWindowTest {
    @Test fun hoveredDownloadButtonCanBecomeProgressInAWindowsWindow() {
        checkDownloadTransition(800)
    }

    @Test fun immediateDownloadClickCanBecomeProgressInAWindowsWindow() {
        checkDownloadTransition(50)
    }

    private fun checkDownloadTransition(hoverMillis: Long) {
        assumeTrue(System.getProperty("os.name").contains("Windows", ignoreCase = true) && !GraphicsEnvironment.isHeadless())
        File("build/local-review-1.40").mkdirs()
        val failures = CopyOnWriteArrayList<Throwable>()
        val clicks = AtomicInteger()
        val preparing = mutableStateOf<String?>(null)
        val existing = mutableStateOf<DownloadItem?>(null)
        val stream = StreamItem(name = "Local download fixture", infoHash = "a".repeat(40), addonName = "Fixture", addonId = "fixture")
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow()
            window.title = "BOATFLIX — indirme düğmesi testi"
            window.exceptionHandler = WindowExceptionHandler { failures += it }
            window.setSize(900, 240)
            window.setLocation(80, 80)
            window.setContent { NuvioTheme {
                CompositionLocalProvider(LocalStreamDownloadAction provides StreamDownloadAction(
                    onDownload = { clicks.incrementAndGet(); preparing.value = it.downloadSourceKey() },
                    preparingSourceKey = preparing.value, existingDownload = existing.value,
                )) {
                    Column(Modifier.fillMaxSize()) {
                        StreamCard(stream, true, false, false, false, StreamBadgePlacement.BOTTOM,
                            onClick = { error("Download action started playback") })
                    }
                }
            } }
            window.isVisible = true
        }
        fun sendMouse(id: Int, modifiers: Int = 0, button: Int = MouseEvent.NOBUTTON) {
            SwingUtilities.invokeAndWait {
                // The button is centred in the download slot, inside the card's 14dp end padding (dp == AWT px at UI scale 1).
                val x = window.contentPane.width - 14 - (DownloadSourceSlotWidth.value / 2).toInt()
                val y = 38
                val component = SwingUtilities.getDeepestComponentAt(window.contentPane, x, y)
                val point = SwingUtilities.convertPoint(window.contentPane, x, y, component)
                component.dispatchEvent(MouseEvent(component, id, System.currentTimeMillis(), modifiers,
                    point.x, point.y, if (button == MouseEvent.NOBUTTON) 0 else 1, false, button))
            }
        }
        try {
            Thread.sleep(700)
            sendMouse(MouseEvent.MOUSE_ENTERED)
            sendMouse(MouseEvent.MOUSE_MOVED)
            Thread.sleep(hoverMillis)
            SwingUtilities.invokeAndWait {
                File("build/local-review-1.40/download-window-hover-roots.txt")
                    .writeText("Visible semantics roots after hover: ${window.semanticsOwners.size}")
                assertEquals(1, window.semanticsOwners.size, "The download action must stay in the main scene")
                window.renderImmediately()
            }
            sendMouse(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1)
            sendMouse(MouseEvent.MOUSE_RELEASED, button = MouseEvent.BUTTON1)
            Thread.sleep(80)
            SwingUtilities.invokeAndWait {
                existing.value = DownloadItem("fixture", "movie", "fixture", "movie", "fixture", "Local fixture",
                    streamTitle = "Fixture", providerName = "Local", sourceUrl = "http://127.0.0.1/fixture",
                    fileName = "fixture.mp4", sourceKey = stream.downloadSourceKey(), status = DownloadStatus.Downloading,
                    downloadedBytes = 1, totalBytes = 100, createdAtEpochMs = 1, updatedAtEpochMs = 1)
                preparing.value = null
            }
            Thread.sleep(700)
            SwingUtilities.invokeAndWait { window.renderImmediately() }
            assertEquals(1, clicks.get(), "The real download button must have received the click")
            assertTrue(failures.isEmpty(), failures.joinToString("\n") { it.stackTraceToString() })
        } finally {
            SwingUtilities.invokeAndWait { window.dispose() }
            File("build/local-review-1.40").mkdirs()
            File("build/local-review-1.40/download-window-errors.txt")
                .writeText(failures.joinToString("\n") { it.stackTraceToString() })
        }
    }
}
