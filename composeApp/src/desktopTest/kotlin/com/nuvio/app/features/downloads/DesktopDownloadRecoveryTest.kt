package com.nuvio.app.features.downloads

import java.io.File
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DesktopDownloadRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun item(status: DownloadStatus) = DownloadItem(
        id = "a", contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
        title = "Film", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
        fileName = "Film_mh2x0k1a_1.mkv", status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1,
        downloadedBytes = 400,
    )

    @Test fun aDownloadInterruptedByClosingTheAppStaysDownloading() {
        val restored = restoreDesktopDownloadItem(item(DownloadStatus.Downloading).copy(errorMessage = "HTTP 503"))
        assertEquals(DownloadStatus.Downloading, restored.status)
        assertEquals(400L, restored.downloadedBytes)
        assertNull(restored.errorMessage)
    }

    @Test fun aPausedDownloadStaysPaused() {
        assertEquals(DownloadStatus.Paused, restoreDesktopDownloadItem(item(DownloadStatus.Paused)).status)
    }

    @Test fun otherRecordsAreUnchanged() {
        for (status in DownloadStatus.entries.filter { it != DownloadStatus.Downloading }) {
            val stored = item(status)
            assertSame(stored, restoreDesktopDownloadItem(stored), "$status")
        }
    }

    @Test fun aTransferThatFinishedForAnotherProfileIsNotDownloadedAgain() {
        val folder = temporary.newFolder()
        val running = item(DownloadStatus.Downloading)
        File(folder, running.fileName).writeText("whole film")

        val restored = restoreDesktopDownloadItem(running, folder)
        assertEquals(DownloadStatus.Completed, restored.status)
        assertEquals(File(folder, running.fileName).toURI().toString(), restored.localFileUri)
        assertEquals(10L, restored.downloadedBytes)
        assertEquals(10L, restored.totalBytes)

        // A partial file means the final name was not given yet.
        File(folder, "${running.fileName}.part").writeText("whole")
        assertEquals(DownloadStatus.Downloading, restoreDesktopDownloadItem(running, folder).status)
        assertEquals(DownloadStatus.Downloading, restoreDesktopDownloadItem(running, temporary.newFolder()).status)
    }

    @Test fun aTransferIsStalledAfterThreeMinutesWithoutBytes() {
        assertEquals(180_000L, DownloadStallTimeoutMs)
        assertFalse(isDownloadStalled(lastByteAtMs = 10_000, nowMs = 10_000))
        assertFalse(isDownloadStalled(lastByteAtMs = 10_000, nowMs = 10_000 + DownloadStallTimeoutMs - 1))
        assertTrue(isDownloadStalled(lastByteAtMs = 10_000, nowMs = 10_000 + DownloadStallTimeoutMs))
    }
}
