package com.nuvio.app.features.downloads

import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadsStateUpdatesTest {
    private fun item(id: String, status: DownloadStatus = DownloadStatus.Downloading) = DownloadItem(
        id = id, contentType = "movie", parentMetaId = "tt$id", parentMetaType = "movie", videoId = "tt$id",
        title = "Film $id", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/$id.mkv",
        fileName = "Film_$id.mkv", status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1,
    )

    @Test fun progressSamplesAreProgressOnly() {
        val before = item("a")
        val after = before.copy(downloadedBytes = 10, totalBytes = 100, updatedAtEpochMs = 5,
            downloadSpeedBytesPerSecond = 3, speedUpdatedAtEpochMs = 5, waitingForPlayback = true)
        assertTrue(isProgressOnlyDownloadChange(before, after))
    }

    @Test fun stateTransitionsAreNotProgressOnly() {
        val before = item("a")
        for (status in listOf(DownloadStatus.Paused, DownloadStatus.Completed, DownloadStatus.Failed)) {
            assertFalse(isProgressOnlyDownloadChange(before, before.copy(status = status, downloadedBytes = 10)), "$status")
        }
        assertFalse(isProgressOnlyDownloadChange(before, before.copy(localFileUri = "file:/x.mkv")))
        assertFalse(isProgressOnlyDownloadChange(before, before.copy(errorMessage = "HTTP 503")))
        assertFalse(isProgressOnlyDownloadChange(before, before.copy(selectedTorrentFilename = "x.mkv")))
    }

    @Test fun progressIsPersistedAtMostOncePerSecondAndStateChangesAlways() {
        assertTrue(shouldPersistDownloads(progressOnly = false, nowEpochMs = 1_000, lastPersistAtEpochMs = 999))
        assertFalse(shouldPersistDownloads(progressOnly = true, nowEpochMs = 1_999, lastPersistAtEpochMs = 1_000))
        assertTrue(shouldPersistDownloads(progressOnly = true, nowEpochMs = 2_000, lastPersistAtEpochMs = 1_000))
        // A clock that went backwards must not stop persistence for the jump.
        assertTrue(shouldPersistDownloads(progressOnly = true, nowEpochMs = 500, lastPersistAtEpochMs = 1_000))
    }

    @Test fun automaticRetriesWaitLonger() {
        assertEquals(2_000L, downloadRetryDelayMs(1))
        assertEquals(4_000L, downloadRetryDelayMs(2))
    }

    @Test fun mutateChangesOnlyTheNamedItemAndReportsBeforeAndAfter() {
        val flow = MutableStateFlow(DownloadsUiState(listOf(item("a"), item("b"))))
        val state = SerializedDownloadsState(flow)
        val (before, after) = state.mutate("b") { it.copy(status = DownloadStatus.Completed) }!!
        assertEquals(DownloadStatus.Downloading, before.status)
        assertEquals(DownloadStatus.Completed, after.status)
        assertEquals(listOf(DownloadStatus.Downloading, DownloadStatus.Completed), flow.value.items.map { it.status })
        assertNull(state.mutate("missing") { it })
        state.update { items -> items.filterNot { it.id == "a" } }
        assertEquals(listOf("b"), flow.value.items.map { it.id })
    }
}
