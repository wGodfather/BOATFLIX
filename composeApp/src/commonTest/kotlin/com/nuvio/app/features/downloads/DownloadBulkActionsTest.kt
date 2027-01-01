package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadBulkActionsTest {
    private fun items(vararg statuses: DownloadStatus) = statuses.mapIndexed { index, status ->
        DownloadItem(
            id = "$index", contentType = "movie", parentMetaId = "tt$index", parentMetaType = "movie", videoId = "tt$index",
            title = "Film $index", streamTitle = "Film", providerName = "BOAT", sourceUrl = "https://example.invalid/$index",
            fileName = "Film_$index.mkv", status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1,
        )
    }

    @Test fun oneDownloadNeedsNoButtonForAll() {
        for (status in DownloadStatus.entries) {
            assertEquals(emptyList(), downloadBulkActions(items(status), limited = true), "$status")
        }
    }

    @Test fun eachButtonAppearsWhenItHasSeveralDownloads() {
        assertEquals(
            DownloadBulkAction.entries.toList(),
            downloadBulkActions(
                items(
                    DownloadStatus.Downloading, DownloadStatus.Queued, DownloadStatus.Paused, DownloadStatus.Paused,
                    DownloadStatus.Failed, DownloadStatus.Failed, DownloadStatus.Completed,
                ),
                limited = true,
            ),
        )
    }

    @Test fun withoutAQueueManyDownloadsAreNotStartedAtOnce() {
        val paused = Array(4) { DownloadStatus.Paused }
        assertEquals(emptyList(), downloadBulkActions(items(*paused), limited = false))
        assertEquals(listOf(DownloadBulkAction.ResumeAll), downloadBulkActions(items(*paused), limited = true))
        assertEquals(listOf(DownloadBulkAction.ResumeAll), downloadBulkActions(items(*paused.copyOf(3).requireNoNulls()), limited = false))
    }
}
