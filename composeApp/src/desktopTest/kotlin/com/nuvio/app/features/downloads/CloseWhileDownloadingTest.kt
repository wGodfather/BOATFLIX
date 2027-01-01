package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class CloseWhileDownloadingTest {
    private fun item(id: String, status: DownloadStatus) = DownloadItem(
        id = id, contentType = "movie", parentMetaId = id, parentMetaType = "movie", videoId = id,
        title = "Film", streamTitle = "Film", providerName = "BOAT", sourceUrl = "https://example.invalid/$id",
        fileName = "Film_$id.mkv", status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1,
    )

    private val asked = setOf("a", "b")

    private fun decide(a: DownloadStatus, b: DownloadStatus, vararg others: DownloadItem) =
        pendingCloseFor(asked, listOf(item("a", a), item("b", b)) + others)

    @Test fun onlyRunningAndWaitingDownloadsKeepTheAppOpen() {
        val items = DownloadStatus.entries.map { item(it.name, it) }
        assertEquals(setOf("Downloading", "Queued"), unfinishedDownloadIds(items))
    }

    @Test fun theAppClosesOnceEveryDownloadHasEnded() {
        assertEquals(PendingClose.Wait, decide(DownloadStatus.Downloading, DownloadStatus.Queued))
        assertEquals(PendingClose.Wait, decide(DownloadStatus.Completed, DownloadStatus.Downloading))
        assertEquals(PendingClose.Close, decide(DownloadStatus.Completed, DownloadStatus.Failed))
        assertEquals(
            PendingClose.Wait,
            decide(DownloadStatus.Completed, DownloadStatus.Completed, item("added later", DownloadStatus.Queued)),
        )
    }

    @Test fun pausingRemovingOrSwitchingTheProfileIsNotDone() {
        assertEquals(PendingClose.Drop, decide(DownloadStatus.Completed, DownloadStatus.Paused))
        assertEquals(PendingClose.Drop, pendingCloseFor(asked, emptyList()))
        assertEquals(PendingClose.Drop, pendingCloseFor(asked, listOf(item("other profile", DownloadStatus.Completed))))
    }
}
