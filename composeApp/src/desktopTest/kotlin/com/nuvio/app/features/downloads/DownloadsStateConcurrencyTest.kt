package com.nuvio.app.features.downloads

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadsStateConcurrencyTest {
    private fun item(id: String) = DownloadItem(
        id = id, contentType = "movie", parentMetaId = "tt$id", parentMetaType = "movie", videoId = "tt$id",
        title = "Film $id", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/$id.mkv",
        fileName = "Film_$id.mkv", status = DownloadStatus.Downloading, createdAtEpochMs = 1, updatedAtEpochMs = 1,
    )

    @Test fun concurrentCallbacksNeverLoseEachOthersChanges() {
        val ids = (1..8).map { "d$it" }
        val flow = MutableStateFlow(DownloadsUiState(ids.map(::item)))
        val state = SerializedDownloadsState(flow)
        val updatesPerThread = 5_000
        val start = CountDownLatch(1)
        val workers = ids.map { id ->
            thread {
                start.await()
                repeat(updatesPerThread) {
                    state.mutate(id) { it.copy(downloadedBytes = it.downloadedBytes + 1) }
                }
                // The state change of this download must survive the other downloads' progress.
                state.mutate(id) { it.copy(status = DownloadStatus.Completed) }
            }
        }
        start.countDown()
        workers.forEach { it.join() }

        val items = flow.value.items
        assertEquals(ids, items.map { it.id })
        items.forEach { item ->
            assertEquals(updatesPerThread.toLong(), item.downloadedBytes, item.id)
            assertEquals(DownloadStatus.Completed, item.status, item.id)
        }
    }

    @Test fun concurrentAddsAndRemovesKeepEveryOtherItem() {
        val flow = MutableStateFlow(DownloadsUiState(listOf(item("keep"))))
        val state = SerializedDownloadsState(flow)
        val start = CountDownLatch(1)
        val adders = (1..4).map { worker ->
            thread {
                start.await()
                repeat(500) { n ->
                    val id = "w$worker-$n"
                    state.update { listOf(item(id)) + it }
                    state.mutate("keep") { it.copy(downloadedBytes = it.downloadedBytes + 1) }
                    state.update { items -> items.filterNot { it.id == id } }
                }
            }
        }
        start.countDown()
        adders.forEach { it.join() }
        assertEquals(listOf("keep"), flow.value.items.map { it.id })
        assertEquals(2_000L, flow.value.items.single().downloadedBytes)
    }
}
