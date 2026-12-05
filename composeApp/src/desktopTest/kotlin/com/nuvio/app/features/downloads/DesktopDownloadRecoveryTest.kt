package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DesktopDownloadRecoveryTest {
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

    @Test fun aTransferIsStalledAfterThreeMinutesWithoutBytes() {
        assertEquals(180_000L, DownloadStallTimeoutMs)
        assertFalse(isDownloadStalled(lastByteAtMs = 10_000, nowMs = 10_000))
        assertFalse(isDownloadStalled(lastByteAtMs = 10_000, nowMs = 10_000 + DownloadStallTimeoutMs - 1))
        assertTrue(isDownloadStalled(lastByteAtMs = 10_000, nowMs = 10_000 + DownloadStallTimeoutMs))
    }
}
