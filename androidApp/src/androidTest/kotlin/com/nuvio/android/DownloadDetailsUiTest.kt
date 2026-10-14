package com.nuvio.android

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.library.LibraryScreen
import com.nuvio.app.features.streams.StreamItem
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises real progress/controls using bytes generated only inside the disposable emulator. */
@RunWith(AndroidJUnit4::class)
class DownloadDetailsUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun activeLibraryDownloadShowsItsRingSpeedSourceAndPauseControl() {
        val server = ServerSocket(0)
        val stopped = AtomicBoolean(false)
        val worker = thread(isDaemon = true, name = "generated-download-ui-fixture") {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrBlank()) { }
                    val output = socket.getOutputStream()
                    output.write("HTTP/1.1 200 OK\r\nContent-Length: 33554432\r\nContent-Type: video/mp4\r\nConnection: close\r\n\r\n".toByteArray())
                    val block = ByteArray(65536)
                    repeat(512) { if (!stopped.get()) { output.write(block); output.flush(); Thread.sleep(20) } }
                }
            }
        }
        val id = "generated-download-details-qa"
        var downloadId: String? = null
        try {
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent { NuvioTheme { LibraryScreen() } }
                DownloadsRepository.enqueueFromStream(contentType = "movie", videoId = id, parentMetaId = id,
                    parentMetaType = "movie", title = "Generated download preview", logo = null, poster = null,
                    background = null, seasonNumber = null, episodeNumber = null, episodeTitle = null, episodeThumbnail = null,
                    stream = StreamItem(name = "Fixture source", url = "http://127.0.0.1:${server.localPort}/preview.mp4",
                        addonName = "Local fixture", addonId = "local.fixture"))
            }
            val deadline = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < deadline) {
                val item = DownloadsRepository.uiState.value.items.firstOrNull { it.parentMetaId == id }
                downloadId = item?.id
                if ((item?.downloadedBytes ?: 0) >= 1_000_000 && (item?.downloadSpeedBytesPerSecond ?: 0) > 0) break
                Thread.sleep(100)
            }
            val item = DownloadsRepository.uiState.value.items.first { it.parentMetaId == id }
            assertTrue(item.totalBytes == 33554432L && (item.downloadSpeedBytesPerSecond ?: 0) > 0)
            compose.onNodeWithText("Downloads").performClick()
            compose.onNodeWithTag("download-row-${item.id}").assertIsDisplayed()
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val image = instrumentation.uiAutomation.takeScreenshot()
            val output = File(instrumentation.targetContext.getExternalFilesDir(null), "download-details-qa/library-active.png")
            output.parentFile!!.mkdirs()
            output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; image.recycle()
            compose.onNodeWithText("Fixture source").performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("Pause").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Paused").performScrollTo().assertIsDisplayed()
        } finally {
            stopped.set(true); server.close(); worker.join(1000)
            downloadId?.let { key -> compose.activityRule.scenario.onActivity { DownloadsRepository.cancelDownload(key) } }
        }
    }
}
